package com.centroconectado.api.usuarios.dto;

import java.time.LocalDateTime;

import com.centroconectado.api.usuarios.AccionFacultad;
import com.centroconectado.api.usuarios.FacultadAuditoria;
import com.centroconectado.api.usuarios.FacultadPublicacion;

/** Una línea de la auditoría de facultades: qué, quién y cuándo. */
public record FacultadAuditoriaDto(Long id, FacultadPublicacion facultad, AccionFacultad accion, Long actorId,
                                   String actor, LocalDateTime fecha) {

    public static FacultadAuditoriaDto de(FacultadAuditoria a) {
        return new FacultadAuditoriaDto(a.getId(), a.getFacultad(), a.getAccion(), a.getActor().getId(),
                a.getActor().getNombreCompleto(), a.getFecha());
    }
}
