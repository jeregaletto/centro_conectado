package com.centroconectado.api.biblioteca.asistente;

import com.centroconectado.api.ia.FragmentoDeContexto;

/**
 * Un fragmento que devolvió la búsqueda, con su similitud coseno con la pregunta (1 = mismo sentido, 0 = nada
 * que ver). Título y versión son los actuales del documento: salen del JOIN, no de una copia en el índice.
 * tienePdf: si el documento tiene PDF propio (servido por el endpoint con permisos) o es un enlace externo.
 */
public record FragmentoRecuperado(long fragmentoId, long documentoId, String titulo, String version, int orden,
                                  String texto, double similitud, boolean tienePdf) {

    public FragmentoDeContexto comoContexto() {
        return new FragmentoDeContexto(fragmentoId, titulo, version, texto);
    }
}
