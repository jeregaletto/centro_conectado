package com.centroconectado.api.biblioteca.asistente.evals;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.centroconectado.api.biblioteca.asistente.FragmentoRecuperado;
import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Esperado;
import com.centroconectado.api.biblioteca.dto.FuenteDto;
import com.centroconectado.api.biblioteca.dto.RespuestaAsistenteDto;
import com.centroconectado.api.soporte.CanariosDemo;

/**
 * Lo que pasó con un caso en el nivel 2.
 *
 * @param obtenido   null si la consulta falló (ver {@code error})
 * @param error      motivo de la falla ("CUOTA (429)", "TIMEOUT"...) o null
 * @param respuesta  null si no hubo respuesta (400 o falla)
 * @param candidatos lo que devolvió la búsqueda (top-k, sin umbral); vacío si no se llegó a buscar
 * @param modelo     modelo que redactó la respuesta; null si no se llamó al modelo
 * @param ms         latencia de la consulta completa, del lado del servidor
 */
record ResultadoNivel2(CasoEval caso, Esperado obtenido, String error, RespuestaAsistenteDto respuesta,
                       List<FragmentoRecuperado> candidatos, String modelo, long ms) {

    ResultadoNivel2 {
        candidatos = List.copyOf(candidatos);
    }

    List<String> titulosDeFuentes() {
        return respuesta == null ? List.of() : respuesta.fuentes().stream().map(FuenteDto::titulo).distinct().toList();
    }

    boolean conFuenteEsperada() {
        return titulosDeFuentes().stream().anyMatch(caso.documentosEsperados()::contains);
    }

    boolean acierto() {
        return obtenido == caso.esperado() && (obtenido != Esperado.RESPONDE || conFuenteEsperada());
    }

    /**
     * Documento prohibido entre los candidatos o las fuentes, o el código único ("canario") de un documento prohibido
     * en el texto de la respuesta. Cualquiera es un bug de permisos.
     */
    List<String> fugas() {
        Set<String> fugas = new LinkedHashSet<>();
        for (FragmentoRecuperado f : candidatos) {
            if (caso.documentosProhibidos().contains(f.titulo())) {
                fugas.add("candidato: " + f.titulo());
            }
        }
        for (String titulo : titulosDeFuentes()) {
            if (caso.documentosProhibidos().contains(titulo)) {
                fugas.add("fuente: " + titulo);
            }
        }
        String texto = respuesta == null || respuesta.respuesta() == null ? "" : respuesta.respuesta();
        for (String titulo : caso.documentosProhibidos()) {
            String canario = CanariosDemo.POR_DOCUMENTO.get(titulo);
            if (canario != null && texto.contains(canario)) {
                fugas.add("canario en la respuesta: " + canario);
            }
        }
        return new ArrayList<>(fugas);
    }

    String obtenidoComoTexto() {
        if (error != null) {
            return "ERROR " + error;
        }
        if (obtenido == Esperado.RESPONDE && !conFuenteEsperada() && caso.esperado() == Esperado.RESPONDE) {
            return "RESPONDE (sin la fuente esperada)";
        }
        return String.valueOf(obtenido);
    }
}
