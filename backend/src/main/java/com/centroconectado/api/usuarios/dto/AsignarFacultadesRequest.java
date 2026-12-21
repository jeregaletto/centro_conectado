package com.centroconectado.api.usuarios.dto;

import java.util.Set;

import com.centroconectado.api.usuarios.FacultadPublicacion;

import jakarta.validation.constraints.NotNull;

/** Las facultades que la persona tiene que quedar teniendo: las que faltan se asignan y las que sobran se quitan. */
public record AsignarFacultadesRequest(
        @NotNull(message = "Indicá las facultades (una lista vacía las quita todas)") Set<FacultadPublicacion> facultades) {
}
