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

    public AuthController(AuthService authService) {
        this.authService = authService;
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

    @PostMapping("/cadastro")
    public CadastroResponse cadastro(@Valid @RequestBody CadastroRequest req,
                                     HttpServletRequest request,
                                     HttpServletResponse response) {
        return authService.iniciarCadastro(req, request);
    }

    @PostMapping("/verificar-email")
    public CadastroResponse verificar(@RequestBody java.util.Map<String,String> body,
            HttpServletRequest request, HttpServletResponse response) {
        return authService.confirmarCadastro(body.get("codigo"), request, response);
    }

    @PostMapping("/reenviar-verificacao")
    public CadastroResponse reenviar(HttpServletRequest request) {
        return authService.reenviarCodigo(request);
    }

    @GetMapping("/eu")
    public UsuarioResponse eu(@AuthenticationPrincipal Usuario usuario) {
        if (usuario == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Usuário não autenticado");
        }
        return UsuarioResponse.de(usuario);
    }
}
