package com.centroconectado.api.biblioteca.dto;

import java.time.LocalDateTime;

import com.centroconectado.api.biblioteca.EstadoIndexacion;

/** Texto de un documento y estado de su índice (solo para quien gestiona la biblioteca). */
public record ContenidoDto(Long documentoId, String titulo, String texto, EstadoIndexacion estado,
                           LocalDateTime indexadoEn, int fragmentos, boolean asistenteHabilitado) {
}
