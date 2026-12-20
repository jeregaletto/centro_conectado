package com.centroconectado.api.puesto.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Código de acceso para ver las tareas y el avance de un área ajena, en solo lectura. */
public record DesbloqueoAreaRequest(
        @NotNull(message = "Elegí un área") @Positive(message = "Elegí un área") Long sectorId,
        @NotBlank(message = "Ingresá el código de acceso") @Size(max = 64, message = "El código es demasiado largo") String codigo) {
}
