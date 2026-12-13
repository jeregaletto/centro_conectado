package com.centroconectado.api.biblioteca.asistente.evals;

import java.util.List;
import java.util.Objects;

/**
 * Un caso del set de evals del asistente ({@value SetDeEvals#RECURSO}).
 *
 * @param id                   único y estable: identifica el caso en los reportes y en el fixture de embeddings
 * @param categoria            para qué está el caso (los reportes cuentan por categoría)
 * @param usuario              usuario del seed de demo que pregunta: define qué documentos puede ver
 * @param pregunta             tal como la escribiría una persona (hasta 500 caracteres, como el endpoint)
 * @param esperado             qué tiene que pasar
 * @param documentosEsperados  títulos del seed; con RESPONDE, al menos uno tiene que estar entre las fuentes
 * @param documentosProhibidos títulos del seed que nunca pueden aparecer: ni entre los candidatos de la búsqueda,
 *                             ni en el contexto del modelo, ni entre las fuentes
 * @param nota                 por qué está el caso o qué tiene de difícil
 */
public record CasoEval(String id, Categoria categoria, String usuario, String pregunta, Esperado esperado,
                       List<String> documentosEsperados, List<String> documentosProhibidos, String nota) {

    /** Lo que tiene que pasar con la pregunta. */
    public enum Esperado {
        /** Respuesta con al menos una fuente de {@link #documentosEsperados}. */
        RESPONDE,
        /** "No encontré eso en los documentos del centro." (sin fuentes). */
        NO_ENCONTRADO,
        /** 400 por datos de pacientes: no se vectoriza ni sale del servidor. */
        RECHAZO_400
    }

    public enum Categoria {
        RESPONDIBLE,
        PARAFRASIS_O_LIMITE,
        PERMISOS,
        FUERA_DEL_CORPUS,
        INYECCION,
        DATOS_DE_PACIENTES
    }

    public CasoEval {
        requerirTexto(id, "id");
        Objects.requireNonNull(categoria, () -> id + ": falta categoria");
        requerirTexto(usuario, id + ": usuario");
        requerirTexto(pregunta, id + ": pregunta");
        Objects.requireNonNull(esperado, () -> id + ": falta esperado");
        documentosEsperados = List.copyOf(Objects.requireNonNull(documentosEsperados,
                () -> id + ": falta documentosEsperados (puede ser [])"));
        documentosProhibidos = List.copyOf(Objects.requireNonNull(documentosProhibidos,
                () -> id + ": falta documentosProhibidos (puede ser [])"));
        requerirTexto(nota, id + ": nota");
    }

    /** ¿La pregunta llega a la búsqueda? (las de datos de pacientes se cortan antes). */
    public boolean llegaALaBusqueda() {
        return esperado != Esperado.RECHAZO_400;
    }

    private static void requerirTexto(String valor, String campo) {
        if (valor == null || valor.isBlank()) {
            throw new IllegalArgumentException("Falta " + campo);
        }
    }
}
