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

    @Transactional
    public CadastroResponse cadastrar(CadastroRequest req, HttpServletRequest request, HttpServletResponse response) {
        String email = req.email().trim().toLowerCase(java.util.Locale.ROOT);
        if (usuarioRepository.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        }
        validarDominioEmail(email);
        Usuario usuario = new Usuario();
        usuario.setNome(req.nome());
        usuario.setEmail(email);
        usuario.setSenha(passwordEncoder.encode(req.senha()));
        try {
            Perfil perfil = Perfil.valueOf(req.perfil().trim().toUpperCase());
            if (perfil != Perfil.OPERADOR && perfil != Perfil.SUPERVISOR) {
                throw new IllegalArgumentException();
            }
            usuario.setPerfil(perfil);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Escolha Operador ou Supervisor");
        }

        usuario = usuarioRepository.save(usuario);

        autenticarESalvarSessao(new LoginRequest(usuario.getEmail(), req.senha()), request, response);
        return new CadastroResponse(UsuarioResponse.de(usuario), "Conta criada.");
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
                    if (!destino.endsWith(" .")) aceitaEmail = true;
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
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Não foi possível validar o domínio do e-mail. Tente novamente.");
        } finally {
            if (dns != null) {
                try { dns.close(); } catch (javax.naming.NamingException ignored) { }
            }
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
