package com.centroconectado.api.usuarios.dto;

import com.centroconectado.api.usuarios.Sector;
import com.centroconectado.api.usuarios.TipoArea;

/**
 * Área del Centro. {@code grupo} es el servicio que agrupa sub-áreas (null si no tiene) y {@code seleccionable}
 * dice si la persona la puede elegir como su área.
 */
public record SectorDto(Long id, String codigo, String nombre, String descripcion, TipoArea tipo, String grupo,
                        boolean seleccionable, ContactoDto referente, long integrantes) {

    public static SectorDto de(Sector s, long integrantes) {
        return new SectorDto(s.getId(), s.getCodigo(), s.getNombre(), s.getDescripcion(), s.getTipo(), s.getGrupo(),
                s.isSeleccionable(), ContactoDto.de(s.getReferente()), integrantes);
    }
}
