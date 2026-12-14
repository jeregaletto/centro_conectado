package com.centroconectado.api.biblioteca.dto;

import java.util.List;

/**
 * Respuesta de POST /api/biblioteca/asistente/fragmentos: los mismos fragmentos que recibiría el modelo en
 * POST /api/biblioteca/asistente (permisos en el SQL y umbral de similitud), del más parecido al menos parecido.
 * Lista vacía: ninguno llegó al umbral.
 */
public record FragmentosDto(List<FragmentoDto> fragmentos) {

    public FragmentosDto {
        fragmentos = List.copyOf(fragmentos);
    }
}
