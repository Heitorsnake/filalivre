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
    public CadastroResponse cadastrar(CadastroRequest req) {
        String email = req.email().trim().toLowerCase(java.util.Locale.ROOT);
        String perfil = req.perfil().trim().toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("OPERADOR", "SUPERVISOR").contains(perfil))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Perfil inválido");
        if (usuarioRepository.existsByEmailIgnoreCase(email))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        Usuario u = new Usuario();
        u.setNome(req.nome().trim());
        u.setEmail(email);
        u.setSenha(passwordEncoder.encode(req.senha()));
        u.setPerfil(Perfil.valueOf(perfil));
        u = usuarioRepository.saveAndFlush(u);
        return new CadastroResponse(UsuarioResponse.de(u), "Conta criada com sucesso. Faça login.");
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
