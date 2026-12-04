package com.filalivre.controller;

import com.filalivre.model.Perfil;
import com.filalivre.model.Usuario;
import com.filalivre.repository.UsuarioRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/relatorios/acessos")
public class RelatorioAcessosController {
    private final EntityManager em;
    private final UsuarioRepository usuarios;

    public RelatorioAcessosController(EntityManager em, UsuarioRepository usuarios) {
        this.em = em;
        this.usuarios = usuarios;
    }

    public record Dia(LocalDate data, long acessos, int pessoas) {}
    public record Pessoa(Long id, String nome, String perfil, long acessos, int diasAtivos, LocalDateTime ultimoAcesso) {}
    public record Relatorio(LocalDate inicio, LocalDate fim, long acessos, long pessoasUnicas,
            double mediaDia, double mediaSemana, double mediaMes, List<Dia> dias,
            List<Pessoa> pessoas, boolean geral) {}

    private static class Contagem {
        long acessos;
        Set<LocalDate> dias = new HashSet<>();
        LocalDateTime ultimo;
        void adicionar(LocalDateTime momento, long total) {
            acessos += total;
            dias.add(momento.toLocalDate());
            if (ultimo == null || momento.isAfter(ultimo)) ultimo = momento;
        }
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPERVISOR','GERENTE','ADMINISTRADOR')")
    @Transactional(readOnly = true)
    public Relatorio consultar(@AuthenticationPrincipal Usuario principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim) {
        if (inicio == null || fim == null || fim.isBefore(inicio)
                || ChronoUnit.DAYS.between(inicio, fim) > 365 || fim.isAfter(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecione até 366 dias, sem datas futuras.");
        }
        Usuario atual = usuarios.findById(principal.getId()).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        if (!atual.isAtivo()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        boolean geral = atual.getPerfil() == Perfil.ADMINISTRADOR;
        if (!geral && atual.getPerfil() != Perfil.SUPERVISOR && atual.getPerfil() != Perfil.GERENTE)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Long mercado = atual.getMercadoId();
        Map<Long, Usuario> contas = new HashMap<>();
        if (geral) {
            for (Usuario u : usuarios.findAll()) contas.put(u.getId(), u);
        } else if (mercado != null) {
            for (Usuario u : em.createQuery("select u from Usuario u where u.mercado.id = :mercado and u.perfil = :perfil", Usuario.class)
                    .setParameter("mercado", mercado).setParameter("perfil", Perfil.OPERADOR).getResultList())
                contas.put(u.getId(), u);
        }
        Map<Long, Contagem> porPessoa = new HashMap<>();
        Map<LocalDate, Long> porDia = new HashMap<>();
        Map<LocalDate, Set<Long>> unicosDia = new HashMap<>();
        if (geral || mercado != null) {
            String jpql = "select r.usuario.id, r.momento from RegistroAcao r where r.acao = 'LOGIN'"
                    + " and r.momento >= :inicio and r.momento < :fim";
            if (!geral) jpql += " and r.usuario.mercado.id = :mercado and r.usuario.perfil = :perfil and r.detalhes = :marca";
            var query = em.createQuery(jpql, Object[].class)
                    .setParameter("inicio", inicio.atStartOfDay()).setParameter("fim", fim.plusDays(1).atStartOfDay());
            if (!geral) query.setParameter("mercado", mercado).setParameter("perfil", Perfil.OPERADOR)
                    .setParameter("marca", "Usuário autenticado | operador mercado=" + mercado);
            try (var registros = query.getResultStream()) {
                registros.forEach(row -> {
                    Long id = (Long) row[0];
                    LocalDateTime momento = (LocalDateTime) row[1];
                    LocalDate data = momento.toLocalDate();
                    porPessoa.computeIfAbsent(id, k -> new Contagem()).adicionar(momento, 1);
                    porDia.merge(data, 1L, Long::sum);
                    unicosDia.computeIfAbsent(data, k -> new HashSet<>()).add(id);
                });
            }
        }
        List<Dia> dias = new ArrayList<>();
        for (LocalDate d = inicio; !d.isAfter(fim); d = d.plusDays(1))
            dias.add(new Dia(d, porDia.getOrDefault(d, 0L), unicosDia.getOrDefault(d, Set.of()).size()));
        List<Pessoa> pessoas = new ArrayList<>();
        for (Usuario u : contas.values()) {
            Contagem c = porPessoa.getOrDefault(u.getId(), new Contagem());
            if (geral && c.acessos == 0) continue;
            pessoas.add(new Pessoa(u.getId(), u.getNome(), u.getPerfil().name(), c.acessos, c.dias.size(), c.ultimo));
        }
        pessoas.sort(Comparator.comparingLong(Pessoa::acessos).reversed().thenComparing(Pessoa::nome));
        long total = dias.stream().mapToLong(Dia::acessos).sum();
        double media = (double) total / dias.size();
        return new Relatorio(inicio, fim, total, porPessoa.size(), media, media * 7, media * 30, dias, pessoas, geral);
    }
}
