package com.filalivre.repository;

import com.filalivre.model.Usuario;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UsuarioRepository extends JpaRepository<Usuario, Long> {

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "mercado")
    Optional<Usuario> findByEmailIgnoreCase(String email);

    @Override
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "mercado")
    Optional<Usuario> findById(Long id);

    boolean existsByEmailIgnoreCase(String email);

}
