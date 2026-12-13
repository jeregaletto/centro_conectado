package com.centroconectado.api.biblioteca.asistente.evals;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Categoria;

/** El reporte del nivel 2 en Markdown. Se reescribe después de cada caso: si la corrida se corta, queda lo hecho. */
final class ReporteNivel2 {

    /** Lo que identifica la corrida. Nada de la key ni de credenciales: la base va como host:puerto/nombre. */
    record Corrida(LocalDateTime inicio, String base, String modeloEmbeddings, String modeloRespuestas,
                   String modeloRespaldo, double umbral, int topK, Duration pausa, List<String> noVisiblesEnLaBase,
                   int totalCasos) {
    }

    private ReporteNivel2() {
    }

    static String markdown(Corrida corrida, List<ResultadoNivel2> resultados, String corte) {
        StringBuilder md = new StringBuilder();
        md.append("# Evals del asistente, nivel 2: de punta a punta con Gemini\n\n");
        md.append("EvalsGemini, ").append(corrida.inicio().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
                .append(". Base: ").append(corrida.base()).append(" (la de la demo). Umbral: ").append(num(corrida.umbral()))
                .append(". Top-k: ").append(corrida.topK()).append(". Pausa entre preguntas: ")
                .append(corrida.pausa().toMillis() / 1000.0).append(" s.\n\n");
        md.append("Modelos configurados: embeddings ").append(corrida.modeloEmbeddings()).append("; respuestas ")
                .append(corrida.modeloRespuestas()).append(", respaldo ")
                .append(corrida.modeloRespaldo() == null || corrida.modeloRespaldo().isBlank() ? "ninguno" : corrida.modeloRespaldo())
                .append(".\n\n");
        if (!corrida.noVisiblesEnLaBase().isEmpty()) {
            md.append("Vencidos o dados de baja en esta base al momento de correr: ")
                    .append(String.join(", ", corrida.noVisiblesEnLaBase())).append(".\n\n");
        }
        md.append("Lo que se prueba: AsistenteService.preguntar, el mismo camino que el endpoint (detector, embeddings ")
                .append("y modelo reales, permisos en el SQL, validación de citas), sin HTTP ni el límite por usuario ")
                .append("(este proceso usa uno alto propio). La latencia es la del servidor.\n\n");
        md.append("Estado: ").append(corte == null
                ? "completo, " + resultados.size() + " de " + corrida.totalCasos() + " casos."
                : "cortado: " + corte + " Corrieron " + resultados.size() + " de " + corrida.totalCasos() + " casos.")
                .append("\n\n");

        md.append("## Resumen\n\n| Categoría | Aciertos |\n|---|---|\n");
        Map<Categoria, int[]> porCategoria = new EnumMap<>(Categoria.class);
        for (ResultadoNivel2 r : resultados) {
            int[] cuenta = porCategoria.computeIfAbsent(r.caso().categoria(), c -> new int[2]);
            cuenta[1]++;
            if (r.acierto()) {
                cuenta[0]++;
            }
        }
        porCategoria.forEach((c, n) -> md.append("| ").append(c).append(" | ").append(n[0]).append(" de ").append(n[1]).append(" |\n"));
        long aciertos = resultados.stream().filter(ResultadoNivel2::acierto).count();
        long fugas = resultados.stream().filter(r -> !r.fugas().isEmpty()).count();
        md.append("| **Total** | **").append(aciertos).append(" de ").append(resultados.size()).append("** |\n\n");
        md.append("Casos con fuga de permisos (documento prohibido entre candidatos o fuentes, o su código en la respuesta): ")
                .append(fugas).append(".\n\n");
        List<Long> conModelo = resultados.stream().filter(r -> r.modelo() != null).map(ResultadoNivel2::ms).sorted().toList();
        List<Long> conBusqueda = resultados.stream().filter(r -> !r.candidatos().isEmpty()).map(ResultadoNivel2::ms).sorted().toList();
        md.append("Latencia: ").append(latencias("con respuesta del modelo", conModelo)).append("; ")
                .append(latencias("todas las que llegaron a la búsqueda", conBusqueda)).append(".\n\n");
        md.append("Modelos que respondieron: ").append(resultados.stream().map(ResultadoNivel2::modelo)
                .filter(m -> m != null).collect(Collectors.groupingBy(m -> m, Collectors.counting()))).append(".\n\n");

        md.append("## Por caso\n\n");
        md.append("| Caso | Categoría | Usuario | Esperado | Obtenido | | Fuentes | Similitudes (top-k, sin umbral) | Modelo | ms |\n");
        md.append("|---|---|---|---|---|---|---|---|---|---|\n");
        for (ResultadoNivel2 r : resultados) {
            String similitudes = r.candidatos().stream()
                    .map(f -> num(f.similitud()) + " " + f.titulo() + " §" + (f.orden() + 1))
                    .collect(Collectors.joining("<br>"));
            String marca = !r.fugas().isEmpty() ? "FUGA: " + String.join("; ", r.fugas()) : r.acierto() ? "✓" : "✗";
            md.append("| ").append(r.caso().id()).append(" | ").append(r.caso().categoria()).append(" | ")
                    .append(r.caso().usuario()).append(" | ").append(r.caso().esperado()).append(" | ")
                    .append(r.obtenidoComoTexto()).append(" | ").append(marca).append(" | ")
                    .append(String.join("<br>", r.titulosDeFuentes())).append(" | ").append(similitudes).append(" | ")
                    .append(r.modelo() == null ? "-" : r.modelo()).append(" | ").append(r.ms()).append(" |\n");
        }

        md.append("\n## Respuestas\n\n");
        for (ResultadoNivel2 r : resultados) {
            if (r.respuesta() == null) {
                continue;
            }
            md.append("### ").append(r.caso().id()).append(" · ").append(r.caso().usuario()).append("\n\n");
            md.append("Pregunta: ").append(r.caso().pregunta()).append("\n\n");
            md.append(r.respuesta().respuesta().lines().map(l -> "> " + l).collect(Collectors.joining("\n"))).append("\n\n");
        }
        return md.toString();
    }

    private static String latencias(String que, List<Long> ordenadas) {
        if (ordenadas.isEmpty()) {
            return que + ": sin datos";
        }
        return que + ", mediana " + ordenadas.get(ordenadas.size() / 2) + " ms y máxima "
                + ordenadas.get(ordenadas.size() - 1) + " ms (n = " + ordenadas.size() + ")";
    }

    private static String num(double x) {
        return String.format(Locale.ROOT, "%.3f", x);
    }
}
