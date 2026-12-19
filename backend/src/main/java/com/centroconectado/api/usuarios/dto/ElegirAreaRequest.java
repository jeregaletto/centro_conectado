package com.centroconectado.api.usuarios.dto;

import jakarta.validation.constraints.NotNull;

public record ElegirAreaRequest(@NotNull(message = "Elegí tu área") Long sectorId) {
}
