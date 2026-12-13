package com.centroconectado.api.biblioteca.dto;

import java.util.List;

/**
 * Respuesta del asistente. Si {@code encontrado} es false, {@code respuesta} es el mensaje fijo de "no encontré"
 * y no hay fuentes; si es true, siempre hay al menos una fuente válida.
 */
public record RespuestaAsistenteDto(boolean encontrado, String respuesta, List<FuenteDto> fuentes) {

    public RespuestaAsistenteDto {
        fuentes = List.copyOf(fuentes);
    }

    public static RespuestaAsistenteDto sinRespuesta(String mensaje) {
        return new RespuestaAsistenteDto(false, mensaje, List.of());
    }
}
