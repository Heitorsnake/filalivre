package com.filalivre.service;

import com.filalivre.dto.CaixaRequest;
import com.filalivre.dto.CaixaResponse;
import com.filalivre.dto.AnydeskRequest;
import com.filalivre.dto.TotaisRequest;
import com.filalivre.model.Caixa;
import com.filalivre.model.StatusCaixa;
import com.filalivre.model.StatusSolicitacao;
import com.filalivre.model.Usuario;
import com.filalivre.repository.CaixaRepository;
import com.filalivre.repository.SolicitacaoRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CaixaService {

    private final CaixaRepository caixaRepository;
    private final SolicitacaoRepository solicitacaoRepository;
    private final AuditoriaService auditoriaService;

    public CaixaService(CaixaRepository caixaRepository,
                        SolicitacaoRepository solicitacaoRepository,
                        AuditoriaService auditoriaService) {
        this.caixaRepository = caixaRepository;
        this.solicitacaoRepository = solicitacaoRepository;
        this.auditoriaService = auditoriaService;
    }

    @Transactional(readOnly = true)
    public List<CaixaResponse> listar(Usuario usuario) {
        if (usuario.getMercado() == null) return List.of();
        return caixaRepository.findAllByMercadoIdAndAtivoTrueOrderByNumeroAsc(usuario.getMercado().getId())
                .stream().map(this::toResponse).toList();
    }

    @Transactional
    public CaixaResponse criar(CaixaRequest req, Usuario usuario) {
        if (usuario.getMercado() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cadastre um mercado antes de criar caixas");
        }
        caixaRepository.bloquearAlocacao();
        Caixa caixa = new Caixa();
        Integer maiorNumero = caixaRepository.findTopByOrderByNumeroDesc()
            .map(Caixa::getNumero)
            .orElse(null);
        caixa.setNumero(maiorNumero == null ? 1 : maiorNumero + 1);
        caixa.setLocalizacao(req.localizacao().trim());
        caixa.setAnydeskId(normalizarAnydeskId(req.anydeskId()));
        caixa.setMercado(usuario.getMercado());
        caixa = caixaRepository.save(caixa);
        return toResponse(caixa);
    }

    @Transactional
    public CaixaResponse editar(Long id, CaixaRequest req, Usuario usuario) {
        Caixa caixa = buscar(id, usuario);
        caixa.setLocalizacao(req.localizacao().trim());
        if (req.anydeskId() != null) {
            caixa.setAnydeskId(normalizarAnydeskId(req.anydeskId()));
        }
        auditoriaService.registrar(usuario, caixa.getNumero(), "CAIXA_EDITADO",
                "Localização alterada para " + caixa.getLocalizacao());
        return toResponse(caixa);
    }

    @Transactional
    public CaixaResponse atualizarAnydesk(Long id, Usuario operador, AnydeskRequest req) {
        Caixa caixa = buscar(id, operador);
        if (caixa.getOperador() != null && !caixa.estaEmAtendimentoPor(operador)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Não é possível alterar o AnyDesk de um caixa em atendimento por outro operador");
        }
        caixa.setAnydeskId(normalizarAnydeskId(req.anydeskId()));
        auditoriaService.registrar(operador, caixa.getNumero(), "CAIXA_ANYDESK_ATUALIZADO",
                "ID AnyDesk do caixa atualizado");
        return toResponse(caixa);
    }

    @Transactional
    public void desativar(Long id, Usuario usuario) {
        Caixa caixa = buscar(id, usuario);
        if (caixa.getOperador() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Finalize o atendimento antes de desativar o caixa");
        }
        caixa.setAtivo(false);
        auditoriaService.registrar(usuario, caixa.getNumero(), "CAIXA_DESATIVADO",
                "Caixa desativado; número preservado para auditoria");
    }

    @Transactional
    public CaixaResponse iniciarAtendimento(Long id, Usuario operador) {
        caixaRepository.bloquearAlocacao();
        if (caixaRepository.existsByOperadorId(operador.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Finalize o atendimento atual antes de assumir outro caixa");
        }
        Caixa caixa = buscar(id, operador);
        if (caixa.getOperador() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Este caixa já está em atendimento");
        }
        caixa.setOperador(operador);
        caixa.setStatus(StatusCaixa.NORMAL);
        caixa.setValorCompra(BigDecimal.ZERO);
        caixa.setQtdItens(0);
        caixa.setInicioAtendimento(LocalDateTime.now());
        auditoriaService.registrar(operador, caixa.getNumero(), "INICIO_ATENDIMENTO",
                "Operador assumiu o caixa");
        return toResponse(caixa);
    }

    @Transactional
    public CaixaResponse alternarEspera(Long id, Usuario usuario) {
        Caixa caixa = buscar(id, usuario);
        exigirOperadorResponsavel(caixa, usuario);
        if (caixa.getStatus() == StatusCaixa.SOLICITACAO || caixa.getStatus() == StatusCaixa.APROVACAO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Não é possível alterar o status: existe uma solicitação em andamento neste caixa");
        }
        if (caixa.getStatus() == StatusCaixa.NORMAL) {
            caixa.setStatus(StatusCaixa.AGUARDANDO);
            auditoriaService.registrar(usuario, caixa.getNumero(), "CAIXA_EM_ESPERA", "Caixa colocado em espera");
        } else {
            caixa.setStatus(StatusCaixa.NORMAL);
            auditoriaService.registrar(usuario, caixa.getNumero(), "ESPERA_REMOVIDA", "Caixa voltou ao normal");
        }
        return toResponse(caixa);
    }

    @Transactional
    public CaixaResponse finalizarAtendimento(Long id, Usuario usuario) {
        Caixa caixa = buscar(id, usuario);
        exigirOperadorResponsavel(caixa, usuario);
        String detalhes = String.format("Compra finalizada: %d itens, R$ %.2f",
                caixa.getQtdItens(), caixa.getValorCompra());
        caixa.setOperador(null);
        caixa.setStatus(StatusCaixa.NORMAL);
        caixa.setValorCompra(BigDecimal.ZERO);
        caixa.setQtdItens(0);
        caixa.setInicioAtendimento(null);
        auditoriaService.registrar(usuario, caixa.getNumero(), "FIM_ATENDIMENTO", detalhes);
        return toResponse(caixa);
    }

    @Transactional
    public CaixaResponse atualizarTotais(Long id, Usuario operador, TotaisRequest req) {
        Caixa caixa = buscar(id, operador);
        exigirOperadorResponsavel(caixa, operador);
        caixa.setValorCompra(req.valorCompra());
        caixa.setQtdItens(req.qtdItens());
        return toResponse(caixa);
    }

    private Caixa buscar(Long id, Usuario usuario) {
        Caixa caixa = caixaRepository.findByIdAndAtivoTrue(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
        if (!usuario.pertenceAoMercado(caixa.getMercado())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado");
        }
        return caixa;
    }

    private void exigirOperadorResponsavel(Caixa caixa, Usuario usuario) {
        if (!caixa.estaEmAtendimentoPor(usuario)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Somente o operador responsável pode alterar este atendimento");
        }
    }

    private CaixaResponse toResponse(Caixa c) {
        boolean pendente = solicitacaoRepository.existsByCaixaIdAndStatus(c.getId(), StatusSolicitacao.PENDENTE);
        return new CaixaResponse(
                c.getId(),
                c.getNumero(),
                c.getLocalizacao(),
                c.isAtivo(),
                c.getStatus(),
                c.getValorCompra(),
                c.getQtdItens(),
                c.getOperador() != null ? c.getOperador().getNome() : null,
                c.getOperador() != null ? c.getOperador().getId() : null,
                c.getInicioAtendimento(),
                pendente,
                c.getAnydeskId());
    }

    static String normalizarAnydeskId(String anydeskId) {
        if (anydeskId == null || anydeskId.isBlank()) return null;
        String endereco = anydeskId.trim().replaceFirst("(?i)^anydesk:", "").strip();
        if (endereco.matches("(?U)[0-9\\s]+")) return endereco.replaceAll("(?U)\\s", "");
        if (endereco.matches("(?i)[a-z0-9._-]+@[a-z0-9._-]+")) return endereco;
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe o ID numérico ou o alias do AnyDesk");
    }
}
