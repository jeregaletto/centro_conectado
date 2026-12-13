package com.centroconectado.api.biblioteca.asistente.evals;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * El archivo de casos, tal como está versionado. Estricto: un campo desconocido, un valor de enum que no existe o un
 * campo obligatorio vacío hacen fallar la carga (un caso mal escrito no se saltea en silencio).
 */
public record SetDeEvals(int version, String descripcion, List<CasoEval> casos) {

    public static final String RECURSO = "evals/asistente-evals.json";

    public SetDeEvals {
        Objects.requireNonNull(descripcion, "descripcion");
        casos = List.copyOf(Objects.requireNonNull(casos, "casos"));
    }

    public static SetDeEvals cargar() {
        ObjectMapper json = new ObjectMapper()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES);
        try (InputStream in = SetDeEvals.class.getClassLoader().getResourceAsStream(RECURSO)) {
            if (in == null) {
                throw new IllegalStateException("No está " + RECURSO + " en el classpath de test");
            }
            return json.readValue(in, SetDeEvals.class);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + RECURSO + ": " + e.getMessage(), e);
        }
    }

    public List<CasoEval> conEsperado(CasoEval.Esperado esperado) {
        return casos.stream().filter(c -> c.esperado() == esperado).toList();
    }

    public List<CasoEval> deCategoria(CasoEval.Categoria categoria) {
        return casos.stream().filter(c -> c.categoria() == categoria).toList();
    }
}
