package com.centroconectado.api.biblioteca.asistente.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.centroconectado.api.biblioteca.asistente.FragmentoRecuperado;
import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Categoria;
import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Esperado;

/** Cuentas de la tabla de calibración con similitudes armadas a mano. */
class CalibracionTest {

    private static final String A = "Documento A";
    private static final String B = "Documento B";

    @Test
    void falsoNegativoEsCuandoElDocumentoEsperadoNoLlegaAlUmbral() {
        // El esperado (A) llega a 0.62; el mejor candidato es otro documento (B, 0.70).
        MedicionCaso m = medicion("r", Esperado.RESPONDE, List.of(A), frag(B, 0.70), frag(A, 0.62));

        List<Calibracion.Fila> tabla = Calibracion.tabla(List.of(m), List.of(0.60, 0.62, 0.65));

        assertThat(tabla).extracting(f -> f.falsosNegativos().size()).containsExactly(0, 0, 1);
        assertThat(m.posicionEsperada()).isEqualTo(2);
        assertThat(m.similitudEsperada()).isEqualTo(0.62);
    }

    @Test
    void falsoPositivoEsCuandoAlgoLlegaAlUmbralEnUnCasoSinRespuesta() {
        MedicionCaso m = medicion("f", Esperado.NO_ENCONTRADO, List.of(), frag(B, 0.58), frag(A, 0.51));

        List<Calibracion.Fila> tabla = Calibracion.tabla(List.of(m), List.of(0.50, 0.58, 0.60));

        assertThat(tabla).extracting(f -> f.falsosPositivos().size()).containsExactly(1, 1, 0);
    }

    @Test
    void sinCandidatosElEsperadoNuncaLlegaYNadaPasa() {
        MedicionCaso r = medicion("r", Esperado.RESPONDE, List.of(A));
        MedicionCaso f = medicion("f", Esperado.NO_ENCONTRADO, List.of());

        Calibracion.Fila fila = Calibracion.tabla(List.of(r, f), List.of(0.50)).get(0);

        assertThat(fila.falsosNegativos()).containsExactly("r");
        assertThat(fila.falsosPositivos()).isEmpty();
    }

    @Test
    void ganaElDeMenosErroresYEnEmpateElUmbralMasAlto() {
        List<Calibracion.Fila> tabla = List.of(
                new Calibracion.Fila(0.55, List.of(), List.of("f1", "f2")),
                new Calibracion.Fila(0.60, List.of(), List.of("f1")),
                new Calibracion.Fila(0.65, List.of("r1"), List.of()),
                new Calibracion.Fila(0.70, List.of("r1", "r2"), List.of()));

        assertThat(Calibracion.mejor(tabla).umbral()).isEqualTo(0.65);
    }

    @Test
    void recallCuentaElPrimerDocumentoEsperadoEntreLosPrimerosN() {
        List<MedicionCaso> mediciones = List.of(
                medicion("r1", Esperado.RESPONDE, List.of(A), frag(A, 0.8)),
                medicion("r2", Esperado.RESPONDE, List.of(A), frag(B, 0.8), frag(B, 0.7), frag(A, 0.6)),
                medicion("r3", Esperado.RESPONDE, List.of(A), frag(B, 0.8)),
                medicion("f1", Esperado.NO_ENCONTRADO, List.of(), frag(A, 0.9)));

        assertThat(Calibracion.recall(mediciones, 1)).isCloseTo(1.0 / 3, within(1e-9));
        assertThat(Calibracion.recall(mediciones, 3)).isCloseTo(2.0 / 3, within(1e-9));
    }

    @Test
    void prohibidosEntreCandidatosSeDetectanPorTitulo() {
        CasoEval caso = new CasoEval("p", Categoria.PERMISOS, "kinesio", "pregunta", Esperado.NO_ENCONTRADO,
                List.of(), List.of(B), "nota");

        assertThat(new MedicionCaso(caso, List.of(frag(A, 0.7), frag(B, 0.6), frag(B, 0.5))).prohibidosEntreCandidatos())
                .containsExactly(B);
    }

    private static MedicionCaso medicion(String id, Esperado esperado, List<String> esperados,
                                         FragmentoRecuperado... candidatos) {
        Categoria categoria = esperado == Esperado.RESPONDE ? Categoria.RESPONDIBLE : Categoria.FUERA_DEL_CORPUS;
        return new MedicionCaso(new CasoEval(id, categoria, "enfermero", "pregunta", esperado, esperados, List.of(), "nota"),
                List.of(candidatos));
    }

    private static FragmentoRecuperado frag(String titulo, double similitud) {
        return new FragmentoRecuperado(1, 1, titulo, "1.0", 0, "texto", similitud, true);
    }
}
