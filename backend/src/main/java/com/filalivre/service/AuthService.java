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

    private final EmailVerificacao emailVerificacao;

    public AuthService(UsuarioRepository usuarioRepository,
                       AuthenticationManager authenticationManager,
                       SecurityContextRepository securityContextRepository,
                       PasswordEncoder passwordEncoder,
                       AuditoriaService auditoriaService, EmailVerificacao emailVerificacao) {
        this.emailVerificacao = emailVerificacao;
        this.usuarioRepository = usuarioRepository;
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditoriaService = auditoriaService;
    }

    private final java.security.SecureRandom random = new java.security.SecureRandom();
    private static final String PENDENTE = "cadastroPendente";
    private record Pendente(CadastroRequest dados, String hash, long expira, long enviado, int tentativas, int envios) {}

    public CadastroResponse iniciarCadastro(CadastroRequest req, HttpServletRequest request) {
        String email = req.email().trim().toLowerCase(java.util.Locale.ROOT);
        if (usuarioRepository.existsByEmailIgnoreCase(email))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        String perfil = req.perfil().trim().toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("OPERADOR", "SUPERVISOR").contains(perfil))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Perfil inválido");
        var sessao = request.getSession();
        synchronized (sessao) {
            Pendente anterior = (Pendente) sessao.getAttribute(PENDENTE);
            if (anterior != null && System.currentTimeMillis() - anterior.enviado() < 60000)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Aguarde 60 segundos antes de enviar outro código");
            int envios = anterior == null || System.currentTimeMillis() > anterior.expira() ? 0 : anterior.envios();
            if (envios >= 5) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Limite de envios atingido. Aguarde a expiração.");
            enviarCodigo(new CadastroRequest(req.nome().trim(), email, passwordEncoder.encode(req.senha()), perfil), sessao, envios);
        }
        return new CadastroResponse(null, "Código enviado ao e-mail.");
    }

    private void enviarCodigo(CadastroRequest dados, jakarta.servlet.http.HttpSession sessao, int envios) {
        String codigo = String.format(java.util.Locale.ROOT, "%06d", random.nextInt(1000000));
        long agora = System.currentTimeMillis();
        long expira = agora + java.time.Duration.ofMinutes(15).toMillis();
        emailVerificacao.enviar(dados.email(), codigo, java.time.Instant.ofEpochMilli(expira));
        sessao.setAttribute(PENDENTE, new Pendente(dados, passwordEncoder.encode(codigo), expira, agora, 0, envios + 1));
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
