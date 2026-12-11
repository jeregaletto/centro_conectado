package com.centroconectado.api.biblioteca.ingesta;

/** Cambió algo de un documento que afecta su índice (texto, título, versión o se reactivó). */
public record DocumentoModificadoEvent(long documentoId) {
}
