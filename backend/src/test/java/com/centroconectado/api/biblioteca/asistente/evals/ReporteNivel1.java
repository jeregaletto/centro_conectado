package com.centroconectado.api.biblioteca.asistente.evals;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Esperado;

/** El reporte del nivel 1 en Markdown: resumen, tabla de calibración y similitudes por caso. */
final class ReporteNivel1 {

    private ReporteNivel1() {
    }

    static String markdown(SetDeEvals set, List<MedicionCaso> mediciones, String modelo, String generado, int topK,
                           double umbralActual, LocalDate fecha) {
        long respondibles = mediciones.stream().filter(m -> m.caso().esperado() == Esperado.RESPONDE).count();
        long sinRespuesta = mediciones.stream().filter(m -> m.caso().esperado() == Esperado.NO_ENCONTRADO).count();
        long prohibidos = mediciones.stream().mapToLong(m -> m.prohibidosEntreCandidatos().size()).sum();
        List<Calibracion.Fila> tabla = Calibracion.tabla(mediciones, Calibracion.UMBRALES);
        Calibracion.Fila mejor = Calibracion.mejor(tabla);

        StringBuilder md = new StringBuilder();
        md.append("# Evals del asistente, nivel 1: búsqueda\n\n");
        md.append("EvalsRecuperacionIT, ").append(fecha).append(". Embeddings reales de ").append(modelo)
                .append(" precalculados el ").append(generado).append("; PostgreSQL + pgvector con los permisos del SQL. ")
                .append("Top-k: ").append(topK).append(". Umbral configurado: ").append(num(umbralActual)).append(".\n\n");
        md.append("Casos que llegan a la búsqueda: ").append(mediciones.size()).append(" de ").append(set.casos().size())
                .append(" (los de datos de pacientes se cortan antes de vectorizar). Respondibles: ").append(respondibles)
                .append(". Sin respuesta esperada: ").append(sinRespuesta).append(".\n\n");

        md.append("## Resumen\n\n");
        md.append("- Documentos prohibidos entre los candidatos: ").append(prohibidos).append(" (assert duro).\n");
        for (int n : new int[] {1, 3, topK}) {
            double r = Calibracion.recall(mediciones, n);
            md.append("- recall@").append(n).append(": ").append(Math.round(r * respondibles)).append(" de ")
                    .append(respondibles).append(" (").append(Math.round(r * 100)).append(" %)\n");
        }
        double minimaRespondible = mediciones.stream().filter(m -> m.caso().esperado() == Esperado.RESPONDE)
                .mapToDouble(MedicionCaso::similitudEsperada).min().orElse(0);
        double maximaSinRespuesta = mediciones.stream().filter(m -> m.caso().esperado() == Esperado.NO_ENCONTRADO)
                .mapToDouble(MedicionCaso::mejorSimilitud).max().orElse(0);
        md.append("- Similitud del documento esperado, la más baja entre las respondibles: ").append(num(minimaRespondible))
                .append(". Mejor similitud, la más alta entre las sin respuesta: ").append(num(maximaSinRespuesta))
                .append(minimaRespondible > maximaSinRespuesta ? ". No se solapan.\n" : ". Se solapan: ningún umbral separa las dos clases.\n");
        md.append("\nrecall@n: casos RESPONDE con un documento esperado entre los primeros n candidatos, sin umbral.\n\n");

        md.append("## Calibración del umbral\n\n");
        md.append("FN: respondibles cuyo documento esperado no llega al umbral (el modelo no recibe la fuente). ")
                .append("FP: casos sin respuesta esperada con algún fragmento que llega al umbral (se llama al modelo ")
                .append("sin necesidad). Gana el de menos errores; en empate, el umbral más alto.\n\n");
        md.append("| Umbral | FN | FP | Errores | Casos FN | Casos FP |\n|---|---|---|---|---|---|\n");
        for (Calibracion.Fila f : tabla) {
            md.append("| ").append(num2(f.umbral())).append(f.umbral() == umbralActual ? " (actual)" : "")
                    .append(" | ").append(f.falsosNegativos().size())
                    .append(" | ").append(f.falsosPositivos().size())
                    .append(" | ").append(f.errores())
                    .append(" | ").append(String.join(", ", f.falsosNegativos()))
                    .append(" | ").append(String.join(", ", f.falsosPositivos())).append(" |\n");
        }
        md.append("\nMejor por la regla: ").append(num2(mejor.umbral())).append(" (").append(mejor.errores())
                .append(" errores).\n\n");

        md.append("## Por caso\n\n");
        md.append("| Caso | Categoría | Usuario | Esperado | Mejor similitud | Documento esperado (posición, similitud) | Candidatos |\n");
        md.append("|---|---|---|---|---|---|---|\n");
        for (MedicionCaso m : mediciones) {
            CasoEval c = m.caso();
            String esperado = c.esperado() != Esperado.RESPONDE ? "-"
                    : m.posicionEsperada() == 0 ? "fuera del top-" + topK
                    : "#" + m.posicionEsperada() + ", " + num(m.similitudEsperada());
            String candidatos = m.candidatos().stream()
                    .map(f -> num(f.similitud()) + " " + f.titulo() + " §" + (f.orden() + 1))
                    .collect(Collectors.joining("<br>"));
            md.append("| ").append(c.id()).append(" | ").append(c.categoria()).append(" | ").append(c.usuario())
                    .append(" | ").append(c.esperado()).append(" | ").append(num(m.mejorSimilitud()))
                    .append(" | ").append(esperado).append(" | ").append(candidatos).append(" |\n");
        }
        return md.toString();
    }

    private static String num(double x) {
        return String.format(Locale.ROOT, "%.3f", x);
    }

    private static String num2(double x) {
        return String.format(Locale.ROOT, "%.2f", x);
    }
}
