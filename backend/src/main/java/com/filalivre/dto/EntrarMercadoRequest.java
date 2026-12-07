package com.filalivre.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EntrarMercadoRequest(@NotBlank @Size(max = 12) String codigo, @Size(max = 64) String anydeskId) {
    public EntrarMercadoRequest(String codigo) {
        this(codigo, null);
    }
}
