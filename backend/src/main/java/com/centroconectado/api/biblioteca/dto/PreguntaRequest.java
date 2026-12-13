package com.centroconectado.api.biblioteca.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Lo único que manda el cliente: la pregunta. No hay sector, rol ni filtros: el alcance sale del token, y un campo
 * extra en el JSON (por ejemplo "sectorId") se ignora.
 */
public record PreguntaRequest(
        @NotBlank(message = "Escribí una pregunta")
        @Size(max = MAXIMO, message = "La pregunta puede tener hasta 500 caracteres")
        String pregunta) {

    public static final int MAXIMO = 500;
}
