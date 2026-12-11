package com.centroconectado.api.biblioteca.dto;

/** Si el asistente está disponible (hay pgvector y API key). El frontend lo usa para mostrar u ocultar la pantalla. */
public record EstadoAsistenteDto(boolean habilitado) {
}
