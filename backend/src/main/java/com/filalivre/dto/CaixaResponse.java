package com.filalivre.dto;

import com.filalivre.model.StatusCaixa;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CaixaResponse(
        Long id,
        Integer numero,
        String localizacao,
        boolean ativo,
        StatusCaixa status,
        BigDecimal valorCompra,
        Integer qtdItens,
        String operadorNome,
        Long operadorId,
        LocalDateTime inicioAtendimento,
        boolean solicitacaoPendente,
        String anydeskId) {
}
