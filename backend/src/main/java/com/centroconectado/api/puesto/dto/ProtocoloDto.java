package com.centroconectado.api.puesto.dto;

/** tienePdf: se abre por GET /api/biblioteca/documentos/{id}/pdf (con permisos); si no, url es un enlace externo. */
public record ProtocoloDto(Long id, String titulo, String url, boolean tienePdf) {
}
