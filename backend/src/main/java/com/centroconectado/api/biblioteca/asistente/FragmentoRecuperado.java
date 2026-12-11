package com.centroconectado.api.biblioteca.asistente;

import com.centroconectado.api.ia.FragmentoDeContexto;

/**
 * Un fragmento que devolvió la búsqueda, con su similitud coseno con la pregunta (1 = mismo sentido, 0 = nada
 * que ver). Título y versión son los actuales del documento: salen del JOIN, no de una copia en el índice.
 */
public record FragmentoRecuperado(long fragmentoId, long documentoId, String titulo, String version, int orden,
                                  String texto, double similitud) {

    public FragmentoDeContexto comoContexto() {
        return new FragmentoDeContexto(fragmentoId, titulo, version, texto);
    }
}
