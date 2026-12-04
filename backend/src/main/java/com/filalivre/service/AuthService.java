package com.filalivre.service;

import com.filalivre.dto.CadastroRequest;
import com.filalivre.dto.CadastroResponse;
import com.filalivre.dto.LoginRequest;
import com.filalivre.dto.UsuarioResponse;
import com.filalivre.model.Perfil;
import com.filalivre.model.Usuario;
import com.filalivre.repository.UsuarioRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {

    private final UsuarioRepository usuarioRepository;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditoriaService auditoriaService;

    public AuthService(UsuarioRepository usuarioRepository,
                       AuthenticationManager authenticationManager,
                       SecurityContextRepository securityContextRepository,
                       PasswordEncoder passwordEncoder,
                       AuditoriaService auditoriaService) {
        this.usuarioRepository = usuarioRepository;
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditoriaService = auditoriaService;
    }

    @org.springframework.beans.factory.annotation.Value("${EMAILJS_SERVICE_ID:}")
    private String emailServiceId;
    @org.springframework.beans.factory.annotation.Value("${EMAILJS_TEMPLATE_ID:}")
    private String emailTemplateId;
    @org.springframework.beans.factory.annotation.Value("${EMAILJS_PUBLIC_KEY:}")
    private String emailPublicKey;
    @org.springframework.beans.factory.annotation.Value("${EMAILJS_PRIVATE_KEY:}")
    private String emailPrivateKey;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AuthService.class);
    private final java.security.SecureRandom random = new java.security.SecureRandom();
    private final java.net.http.HttpClient mailClient = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5)).build();
    private static final String PENDENTE = "cadastroPendente";
    private record Pendente(CadastroRequest dados, String hash, long expira, long enviado, int tentativas, int envios) {}

    public CadastroResponse iniciarCadastro(CadastroRequest req, HttpServletRequest request) {
        String email = req.email().trim().toLowerCase(java.util.Locale.ROOT);
        if (usuarioRepository.existsByEmailIgnoreCase(email))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        if (!java.util.Set.of("OPERADOR", "SUPERVISOR").contains(req.perfil()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Perfil inválido");
        var sessao = request.getSession();
        synchronized (sessao) {
            Pendente anterior = (Pendente) sessao.getAttribute(PENDENTE);
            if (anterior != null && System.currentTimeMillis() - anterior.enviado() < 60000)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Aguarde 60 segundos antes de enviar outro código");
            int envios = anterior == null || System.currentTimeMillis() > anterior.expira() ? 0 : anterior.envios();
            if (envios >= 5) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Limite de envios atingido. Aguarde a expiração.");
            validarDominioEmail(email);
            enviarCodigo(new CadastroRequest(req.nome(), email, passwordEncoder.encode(req.senha()), req.perfil()), sessao, envios);
        }
        return new CadastroResponse(null, "Código enviado ao e-mail.");
    }

    private void enviarCodigo(CadastroRequest dados, jakarta.servlet.http.HttpSession sessao, int envios) {
        if (emailServiceId.isBlank() || emailTemplateId.isBlank() || emailPublicKey.isBlank() || emailPrivateKey.isBlank()) {
            log.warn("EmailJS: configuração incompleta (service={}, template={}, public={}, private={})",
                    !emailServiceId.isBlank(), !emailTemplateId.isBlank(), !emailPublicKey.isBlank(), !emailPrivateKey.isBlank());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Envio de e-mail ainda não configurado");
        }
        String codigo = String.format(java.util.Locale.ROOT, "%06d", random.nextInt(1000000));
        try {
            String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of(
                    "service_id", emailServiceId, "template_id", emailTemplateId, "user_id", emailPublicKey,
                    "accessToken", emailPrivateKey, "template_params", java.util.Map.of("to_email", dados.email(), "code", codigo)));
            var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("https://api.emailjs.com/api/v1.0/email/send"))
                    .timeout(java.time.Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString(json)).build();
            var resp = mailClient.send(req, java.net.http.HttpResponse.BodyHandlers.discarding());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("EmailJS recusou envio: HTTP {}", resp.statusCode());
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Não foi possível enviar o código (EmailJS: " + resp.statusCode() + ").");
            }
            log.info("EmailJS aceitou o envio do código de verificação");
            long agora = System.currentTimeMillis();
            sessao.setAttribute(PENDENTE, new Pendente(dados, passwordEncoder.encode(codigo), agora + 600000, agora, 0, envios + 1));
        } catch (java.io.IOException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Serviço de e-mail indisponível");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Envio interrompido");
        }
    }

    private Pendente obterPendente(jakarta.servlet.http.HttpSession sessao) {
        if (sessao == null || !(sessao.getAttribute(PENDENTE) instanceof Pendente p))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Inicie o cadastro novamente");
        return p;
    }

    public CadastroResponse reenviarCodigo(HttpServletRequest request) {
        var sessao = request.getSession(false);
        obterPendente(sessao);
        synchronized (sessao) {
            var p = obterPendente(sessao);
            long agora = System.currentTimeMillis();
            if (agora - p.enviado() < 60000 || (p.envios() >= 5 && agora < p.expira()))
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Aguarde antes de reenviar");
            enviarCodigo(p.dados(), sessao, agora >= p.expira() ? 0 : p.envios());
        }
        return new CadastroResponse(null, "Novo código enviado.");
    }

    @Transactional
    public CadastroResponse confirmarCadastro(String codigo, HttpServletRequest request, HttpServletResponse response) {
        var sessao = request.getSession(false);
        obterPendente(sessao);
        synchronized (sessao) {
            var p = obterPendente(sessao);
            if (System.currentTimeMillis() >= p.expira() || p.tentativas() >= 5)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Código expirado ou limite atingido. Solicite outro.");
            if (codigo == null || !codigo.matches("[0-9]{6}") || !passwordEncoder.matches(codigo, p.hash())) {
                sessao.setAttribute(PENDENTE, new Pendente(p.dados(), p.hash(), p.expira(), p.enviado(), p.tentativas()+1, p.envios()));
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Código inválido");
            }
            var dados = p.dados();
            if (usuarioRepository.existsByEmailIgnoreCase(dados.email()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
            Usuario u = new Usuario();
            u.setNome(dados.nome());
            u.setEmail(dados.email());
            u.setSenha(dados.senha());
            u.setPerfil(Perfil.valueOf(dados.perfil()));
            u = usuarioRepository.saveAndFlush(u);
            sessao.removeAttribute(PENDENTE);
            return new CadastroResponse(UsuarioResponse.de(u), "E-mail confirmado. Faça login.");
        }
    }

    private void validarDominioEmail(String email) {
        String dominio;
        try {
            dominio = java.net.IDN.toASCII(email.substring(email.lastIndexOf('@') + 1),
                    java.net.IDN.USE_STD3_ASCII_RULES);
            if (!dominio.contains(".") || dominio.endsWith(".")) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Domínio de e-mail inválido");
        }
        java.util.Hashtable<String, String> env = new java.util.Hashtable<>();
        env.put(javax.naming.Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
        env.put(javax.naming.Context.PROVIDER_URL, "dns:");
        env.put("com.sun.jndi.dns.timeout.initial", "1500");
        env.put("com.sun.jndi.dns.timeout.retries", "1");
        javax.naming.directory.DirContext dns = null;
        try {
            dns = new javax.naming.directory.InitialDirContext(env);
            var registros = dns.getAttributes(dominio + ".", new String[]{"MX"});
            var mx = registros.get("MX");
            if (mx != null && mx.size() > 0) {
                boolean aceitaEmail = false;
                for (int i = 0; i < mx.size(); i++) {
                    String destino = mx.get(i).toString().trim();
                    String host = destino.substring(destino.lastIndexOf(' ') + 1);
                    if (!host.equals(".")) aceitaEmail = true;
                }
                if (aceitaEmail) return;
            } else {
                var enderecos = dns.getAttributes(dominio + ".", new String[]{"A", "AAAA"});
                if (enderecos.get("A") != null || enderecos.get("AAAA") != null) return;
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O domínio informado não aceita e-mails");
        } catch (javax.naming.NameNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O domínio do e-mail não existe");
        } catch (javax.naming.NamingException ex) {
            validarDominioViaHttps(dominio);
        } finally {
            if (dns != null) {
                try { dns.close(); } catch (javax.naming.NamingException ignored) { }
            }
        }
    }

    // HTTPS fallback when the hosting network cannot complete a DNS query.
    private void validarDominioViaHttps(String dominio) {
        try {
            var client = java.net.http.HttpClient.newBuilder()
                    .connectTimeout(java.time.Duration.ofSeconds(3)).build();
            var mx = consultarDnsHttps(client, dominio, "MX");
            boolean temMx = false;
            for (var registro : mx.path("Answer")) {
                if (registro.path("type").asInt() == 15) {
                    temMx = true;
                    String valor = registro.path("data").asText().trim();
                    String host = valor.substring(valor.lastIndexOf(' ') + 1);
                    if (!host.isBlank() && !host.equals(".")) return;
                }
            }
            if (!temMx) {
                for (String tipo : new String[]{"A", "AAAA"}) {
                    var resposta = consultarDnsHttps(client, dominio, tipo);
                    int numero = tipo.equals("A") ? 1 : 28;
                    for (var registro : resposta.path("Answer")) {
                        if (registro.path("type").asInt() == numero) return;
                    }
                }
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O domínio informado não aceita e-mails");
        } catch (java.io.IOException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Não foi possível validar o domínio do e-mail. Tente novamente.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Validação de e-mail interrompida. Tente novamente.");
        }
    }

    private com.fasterxml.jackson.databind.JsonNode consultarDnsHttps(
            java.net.http.HttpClient client, String dominio, String tipo)
            throws java.io.IOException, InterruptedException {
        var uri = java.net.URI.create("https://dns.google/resolve?name="
                + java.net.URLEncoder.encode(dominio, java.nio.charset.StandardCharsets.UTF_8)
                + "&type=" + tipo);
        var req = java.net.http.HttpRequest.newBuilder(uri)
                .timeout(java.time.Duration.ofSeconds(4)).GET().build();
        var resposta = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
        if (resposta.statusCode() != 200) throw new java.io.IOException("DNS HTTP indisponível");
        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resposta.body());
        int status = json.path("Status").asInt(-1);
        if (status == 3) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O domínio do e-mail não existe");
        if (status != 0) throw new java.io.IOException("Falha DNS");
        return json;
    }

    public UsuarioResponse login(LoginRequest req, HttpServletRequest request, HttpServletResponse response) {
        return autenticarESalvarSessao(
            new LoginRequest(req.email().trim().toLowerCase(java.util.Locale.ROOT), req.senha()), request, response);
    }

    private UsuarioResponse autenticarESalvarSessao(LoginRequest req, HttpServletRequest request,
                                                    HttpServletResponse response) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(req.email(), req.senha()));
            if (request.getSession(false) != null) {
                request.changeSessionId();
            }
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            securityContextRepository.saveContext(context, request, response);

            Usuario usuario = (Usuario) authentication.getPrincipal();
            String detalhe = "Usuário autenticado";
            if (usuario.getPerfil() == Perfil.OPERADOR && usuario.getMercadoId() != null) {
                detalhe += " | operador mercado=" + usuario.getMercadoId();
            }
            auditoriaService.registrar(usuario, null, "LOGIN", detalhe);
            return UsuarioResponse.de(usuario);
        } catch (org.springframework.security.core.AuthenticationException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "E-mail ou senha inválidos");
        }
    }
}
