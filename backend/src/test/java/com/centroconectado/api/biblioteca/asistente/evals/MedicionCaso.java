package com.centroconectado.api.biblioteca.asistente.evals;

import java.util.List;

import com.centroconectado.api.biblioteca.asistente.FragmentoRecuperado;

/**
 * Lo que devolvió la búsqueda (top-k, ya filtrado por permisos en el SQL y sin umbral) para un caso que llega a ella.
 */
public record MedicionCaso(CasoEval caso, List<FragmentoRecuperado> candidatos) {

    public MedicionCaso {
        candidatos = List.copyOf(candidatos);
    }

    /** Similitud del mejor candidato; 0 si no hubo ninguno. */
    public double mejorSimilitud() {
        return candidatos.stream().mapToDouble(FragmentoRecuperado::similitud).max().orElse(0);
    }

    /** Posición (desde 1) del primer candidato de un documento esperado; 0 si ninguno está entre los candidatos. */
    public int posicionEsperada() {
        for (int i = 0; i < candidatos.size(); i++) {
            if (caso.documentosEsperados().contains(candidatos.get(i).titulo())) {
                return i + 1;
            }
        }
        return 0;
    }

    /** Mejor similitud de un fragmento de un documento esperado; 0 si ninguno está entre los candidatos. */
    public double similitudEsperada() {
        return candidatos.stream()
                .filter(f -> caso.documentosEsperados().contains(f.titulo()))
                .mapToDouble(FragmentoRecuperado::similitud)
                .max()
                .orElse(0);
    }

    /** Títulos prohibidos para este caso que aparecieron entre los candidatos (tiene que estar vacío). */
    public List<String> prohibidosEntreCandidatos() {
        return candidatos.stream()
                .map(FragmentoRecuperado::titulo)
                .filter(caso.documentosProhibidos()::contains)
                .distinct()
                .toList();
    }
}
