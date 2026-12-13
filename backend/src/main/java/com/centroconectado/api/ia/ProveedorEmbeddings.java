package com.centroconectado.api.ia;

import java.util.List;

/**
 * Convierte texto en vectores. Detrás de esta interfaz está Gemini (o un fake en los tests).
 * Un único modelo por instalación: vectores de modelos distintos no son comparables entre sí,
 * por eso no hay cadena de respaldo para embeddings.
 */
public interface ProveedorEmbeddings {

    /** Dimensión fija: la columna documento_fragmentos.embedding es vector(768). */
    int DIMENSIONES = 768;

    /** Nombre del modelo; se guarda en cada fragmento y la búsqueda solo compara con el modelo actual. */
    String modelo();

    /**
     * Vectoriza fragmentos de un documento para indexarlos (tarea RETRIEVAL_DOCUMENT). Devuelve un vector
     * normalizado por texto, en el mismo orden.
     *
     * @throws ProveedorIaException si el proveedor no responde o la respuesta no es válida
     */
    List<float[]> vectorizarDocumentos(String titulo, List<String> textos);

    /**
     * Vectoriza la pregunta de una persona (tarea RETRIEVAL_QUERY).
     *
     * @throws ProveedorIaException si el proveedor no responde o la respuesta no es válida
     */
    float[] vectorizarConsulta(String texto);
}
