package com.centroconectado.api.biblioteca.dto;

import jakarta.validation.constraints.Size;

/** Texto plano del documento para el asistente. Vacío o null = quitar el texto. */
public record GuardarContenidoRequest(@Size(max = GuardarContenidoRequest.MAXIMO) String texto) {

    /** Unas 60 páginas: acota el costo de indexar un documento. */
    public static final int MAXIMO = 200_000;
}
