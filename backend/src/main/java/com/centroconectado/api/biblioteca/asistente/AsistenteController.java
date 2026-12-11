package com.centroconectado.api.biblioteca.asistente;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.centroconectado.api.biblioteca.dto.EstadoAsistenteDto;
import com.centroconectado.api.biblioteca.dto.PreguntaRequest;
import com.centroconectado.api.biblioteca.dto.RespuestaAsistenteDto;
import com.centroconectado.api.security.UsuarioAutenticado;

import jakarta.validation.Valid;

/**
 * Asistente de la biblioteca. Cualquier usuario autenticado puede preguntar: solo recibe respuestas armadas con
 * los documentos que ya puede ver en la biblioteca.
 */
@RestController
@RequestMapping("/api/biblioteca/asistente")
public class AsistenteController {

    private final AsistenteService asistente;
    private final DisponibilidadAsistente disponibilidad;

    public AsistenteController(AsistenteService asistente, DisponibilidadAsistente disponibilidad) {
        this.asistente = asistente;
        this.disponibilidad = disponibilidad;
    }

    /**
     * 200 con la respuesta y sus fuentes (o "No encontré eso..." sin fuentes); 400 si la pregunta está vacía,
     * es muy larga o trae datos de pacientes; 429 si se pasó del límite; 503 si el asistente no está disponible.
     */
    @PostMapping
    public RespuestaAsistenteDto preguntar(@Valid @RequestBody PreguntaRequest request,
                                           @AuthenticationPrincipal UsuarioAutenticado u) {
        return asistente.preguntar(u, request.pregunta());
    }

    @GetMapping("/estado")
    public EstadoAsistenteDto estado() {
        return new EstadoAsistenteDto(disponibilidad.habilitado());
    }
}
