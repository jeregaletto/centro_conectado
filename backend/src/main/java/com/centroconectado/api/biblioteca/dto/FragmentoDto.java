package com.centroconectado.api.biblioteca.dto;

/**
 * Un fragmento que el usuario puede ver, tal como sale de la búsqueda. fragmentoId sirve para citarlo; fragmento es
 * su número dentro del documento, desde 1 (igual que en {@link FuenteDto}). Título y versión son los actuales del
 * documento. similitud: coseno con la pregunta (1 = mismo sentido). tienePdf: el documento se abre por
 * GET /api/biblioteca/documentos/{documentoId}/pdf.
 */
public record FragmentoDto(long fragmentoId, long documentoId, String titulo, String version, int fragmento,
                           String texto, double similitud, boolean tienePdf) {
}
