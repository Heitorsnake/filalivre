package com.filalivre.controller;

import com.filalivre.dto.UsuarioAdminRequest;
import com.filalivre.dto.UsuarioResponse;
import com.filalivre.model.Usuario;
import com.filalivre.repository.UsuarioRepository;
import com.filalivre.service.AuditoriaService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/usuarios")
@PreAuthorize("hasRole('ADMINISTRADOR')")
public class UsuarioController {

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditoriaService auditoriaService;
    private final com.filalivre.repository.CaixaRepository caixas;

    public UsuarioController(UsuarioRepository usuarioRepository,
                             PasswordEncoder passwordEncoder,
                             AuditoriaService auditoriaService, com.filalivre.repository.CaixaRepository caixas) {
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditoriaService = auditoriaService;
        this.caixas = caixas;
    }

    @GetMapping
    public List<UsuarioResponse> listar() {
        return usuarioRepository.findAll().stream().filter(u -> !u.getEmail().endsWith("@deleted.invalid")).map(UsuarioResponse::de).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public UsuarioResponse criar(@Valid @RequestBody UsuarioAdminRequest req,
                                 @AuthenticationPrincipal Usuario logado) {
        String email = req.email().trim().toLowerCase(java.util.Locale.ROOT);
        if (usuarioRepository.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        }
        Usuario usuario = new Usuario();
        usuario.setNome(req.nome());
        usuario.setEmail(email);
        usuario.setSenha(passwordEncoder.encode(req.senha()));
        usuario.setPerfil(req.perfil());
        usuario = usuarioRepository.save(usuario);
        auditoriaService.registrar(logado, null, "USUARIO_CRIADO",
                "Usuário " + usuario.getEmail() + " criado com perfil " + usuario.getPerfil());
        return UsuarioResponse.de(usuario);
    }

    @PatchMapping("/{id}/ativo")
    @Transactional
    public UsuarioResponse alternarAtivo(@PathVariable Long id, @AuthenticationPrincipal Usuario logado) {
        Usuario usuario = usuarioRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário não encontrado"));
        if (usuario.getId().equals(logado.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Você não pode desativar a si mesmo");
        }
        if (usuario.getEmail().endsWith("@deleted.invalid")) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário excluído");
        protegerConta(usuario);
        if (usuario.isAtivo()) exigirSemAtendimento(usuario);
        usuario.setAtivo(!usuario.isAtivo());
        usuario = usuarioRepository.save(usuario);
        auditoriaService.registrar(logado, null, usuario.isAtivo() ? "USUARIO_ATIVADO" : "USUARIO_DESATIVADO",
                "Usuário " + usuario.getEmail());
        return UsuarioResponse.de(usuario);
    }
    @org.springframework.web.bind.annotation.DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void excluir(@PathVariable Long id, @AuthenticationPrincipal Usuario logado) {
        if (id.equals(logado.getId())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Você não pode excluir sua própria conta");
        Usuario usuario = usuarioRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário não encontrado"));
        if (usuario.getEmail().endsWith("@deleted.invalid")) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário excluído");
        protegerConta(usuario);
        exigirSemAtendimento(usuario);
        usuario.setAtivo(false);
        usuario.setEmail(java.util.UUID.randomUUID() + "@deleted.invalid");
        usuario.setSenha(passwordEncoder.encode(java.util.UUID.randomUUID().toString()));
        usuarioRepository.save(usuario);
        auditoriaService.registrar(logado, null, "USUARIO_EXCLUIDO", "Conta " + id + " excluída; histórico preservado");
    }
    private void protegerConta(Usuario usuario) {
        if (java.util.Set.of("admin@filalivre.com", "supervisor@filalivre.com", "operador@filalivre.com").contains(usuario.getEmail()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Conta demonstrativa protegida");
    }

    private void exigirSemAtendimento(Usuario usuario) {
        caixas.bloquearAlocacao();
        if (caixas.existsByOperadorId(usuario.getId()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Finalize o atendimento do operador antes de bloquear a conta");
    }
}
