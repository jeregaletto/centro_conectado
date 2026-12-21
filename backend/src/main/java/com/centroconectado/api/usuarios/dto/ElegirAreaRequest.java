package com.centroconectado.api.usuarios.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Elegir o confirmar el área propia. {@code codigo}: el código de acceso del área nueva. Lo exige el servicio para
 * todo cambio, salvo la primera elección y confirmar la misma área.
 */
public record ElegirAreaRequest(
        @NotNull(message = "Elegí tu área") Long sectorId,
        @Size(max = 64, message = "El código es demasiado largo") String codigo) {
}
