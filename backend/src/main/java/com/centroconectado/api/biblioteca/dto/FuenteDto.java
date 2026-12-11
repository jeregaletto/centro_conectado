package com.centroconectado.api.biblioteca.dto;

/**
 * Una fuente citada por el asistente. Todo sale de la base (no del texto del modelo): documento, título y versión
 * actuales, número de fragmento (desde 1) y el texto del fragmento para que la persona pueda verificar.
 */
public record FuenteDto(long documentoId, String titulo, String version, int fragmento, String extracto) {
}
