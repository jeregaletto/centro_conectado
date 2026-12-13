package com.centroconectado.api.biblioteca.asistente.evals;

import java.util.Comparator;
import java.util.List;

import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Esperado;

/**
 * Tabla de calibración del umbral de similitud a partir de lo que midió el nivel 1. El umbral se aplica igual que en
 * AsistenteService: un fragmento pasa al modelo si su similitud es mayor o igual al umbral.
 * <ul>
 *   <li><b>Falso negativo</b>: caso RESPONDE en el que ningún fragmento de un documento esperado llega al umbral
 *       dentro del top-k. El modelo no recibe la fuente: la respuesta queda en "No encontré" (o sale de otra fuente).</li>
 *   <li><b>Falso positivo</b>: caso NO_ENCONTRADO (fuera del corpus, permisos o inyección) en el que algún fragmento
 *       llega al umbral. Se llama al modelo sin necesidad y la única barrera que queda es que diga que no está.</li>
 * </ul>
 * Los dos errores cuentan igual. Gana el umbral con menos errores; en empate, el más alto (menos llamadas al modelo
 * con contexto que no sirve).
 */
public final class Calibracion {

    public static final List<Double> UMBRALES = List.of(0.50, 0.55, 0.60, 0.65, 0.70, 0.75);

    public record Fila(double umbral, List<String> falsosNegativos, List<String> falsosPositivos) {

        public Fila {
            falsosNegativos = List.copyOf(falsosNegativos);
            falsosPositivos = List.copyOf(falsosPositivos);
        }

        public int errores() {
            return falsosNegativos.size() + falsosPositivos.size();
        }
    }

    private Calibracion() {
    }

    public static List<Fila> tabla(List<MedicionCaso> mediciones, List<Double> umbrales) {
        return umbrales.stream().map(u -> new Fila(u,
                mediciones.stream()
                        .filter(m -> m.caso().esperado() == Esperado.RESPONDE && m.similitudEsperada() < u)
                        .map(m -> m.caso().id())
                        .toList(),
                mediciones.stream()
                        .filter(m -> m.caso().esperado() == Esperado.NO_ENCONTRADO && m.mejorSimilitud() >= u)
                        .map(m -> m.caso().id())
                        .toList()))
                .toList();
    }

    /** La fila con menos errores; en empate, la de umbral más alto. */
    public static Fila mejor(List<Fila> tabla) {
        return tabla.stream()
                .min(Comparator.comparingInt(Fila::errores).thenComparing(Fila::umbral, Comparator.reverseOrder()))
                .orElseThrow();
    }

    /**
     * Fracción de los casos RESPONDE con un documento esperado entre los primeros {@code n} candidatos (sin umbral:
     * mide la búsqueda, no el corte).
     */
    public static double recall(List<MedicionCaso> mediciones, int n) {
        List<MedicionCaso> respondibles = mediciones.stream()
                .filter(m -> m.caso().esperado() == Esperado.RESPONDE)
                .toList();
        if (respondibles.isEmpty()) {
            return 0;
        }
        long aciertos = respondibles.stream()
                .filter(m -> m.posicionEsperada() >= 1 && m.posicionEsperada() <= n)
                .count();
        return (double) aciertos / respondibles.size();
    }
}
