package com.centroconectado.api.usuarios.dto;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.centroconectado.api.usuarios.AlcancePublicacion;
import com.centroconectado.api.usuarios.FacultadPublicacion;
import com.centroconectado.api.usuarios.ReglasPublicacion;
import com.centroconectado.api.usuarios.Rol;
import com.centroconectado.api.usuarios.TipoPublicacion;

/** Un tipo que la persona puede publicar y hasta dónde: lo usa Publicar para filtrar tipos y destinos. */
public record PublicacionPermitidaDto(TipoPublicacion tipo, String etiqueta, AlcancePublicacion alcance) {

    public static List<PublicacionPermitidaDto> de(Map<TipoPublicacion, AlcancePublicacion> opciones) {
        return opciones.entrySet().stream()
                .map(e -> new PublicacionPermitidaDto(e.getKey(), e.getKey().getEtiqueta(), e.getValue()))
                .toList();
    }

    public static List<PublicacionPermitidaDto> de(Rol rol, Set<FacultadPublicacion> facultades) {
        return de(ReglasPublicacion.opciones(rol, facultades));
    }
}
