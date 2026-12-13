package com.centroconectado.api.biblioteca;

/**
 * Estado del índice del asistente para un documento.
 * Invariante: INDEXADO implica que hay fragmentos del texto, el título y la versión actuales.
 */
public enum EstadoIndexacion {
    /** No tiene texto cargado: el asistente no lo usa. */
    SIN_CONTENIDO,
    /** Tiene texto pero todavía no hay fragmentos (recién cargado, editado, renovado o dado de baja). */
    PENDIENTE,
    /** Fragmentos y embeddings al día. */
    INDEXADO,
    /** Falló la última indexación (por ejemplo, cuota de Gemini agotada). Se reintenta con "Reindexar". */
    ERROR
}
