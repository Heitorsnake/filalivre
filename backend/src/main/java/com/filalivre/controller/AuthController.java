package com.filalivre.controller;

import com.filalivre.dto.CadastroRequest;
import com.filalivre.dto.CadastroResponse;
import com.filalivre.dto.LoginRequest;
import com.filalivre.dto.UsuarioResponse;
import com.filalivre.model.Usuario;
import com.filalivre.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final com.filalivre.service.EmailVerificationService verificacao;

    public AuthController(AuthService authService, com.filalivre.service.EmailVerificationService verificacao) {
        this.authService = authService;
        this.verificacao = verificacao;
    }

    @GetMapping("/csrf")
    public java.util.Map<String, String> csrf(CsrfToken csrfToken) {
        return java.util.Map.of("token", csrfToken.getToken());
    }

    @PostMapping("/login")
    public UsuarioResponse login(@Valid @RequestBody LoginRequest req,
                                 HttpServletRequest request,
                                 HttpServletResponse response) {
        return authService.login(req, request, response);
    }

    @PostMapping({"/cadastro", "/reenviar-verificacao"})
    public java.util.Map<String, String> iniciarCadastro(@Valid @RequestBody CadastroRequest req,
                                     HttpServletRequest request) {
        verificacao.iniciar(req, request.getSession());
        return java.util.Map.of("mensagem", "Código enviado.");
    }

    public record Confirmacao(@Valid @jakarta.validation.constraints.NotNull CadastroRequest cadastro,
            @jakarta.validation.constraints.NotBlank String codigo) {}

    @PostMapping("/verificar-email")
    public CadastroResponse confirmarCadastro(@Valid @RequestBody Confirmacao req,
                                     HttpServletRequest request, HttpServletResponse response) {
        verificacao.confirmar(req.cadastro(), req.codigo(), request.getSession());
        return authService.cadastrar(req.cadastro(), request, response);
    }

    @GetMapping("/eu")
    public UsuarioResponse eu(@AuthenticationPrincipal Usuario usuario) {
        if (usuario == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Usuário não autenticado");
        }
        return UsuarioResponse.de(usuario);
    }
}
