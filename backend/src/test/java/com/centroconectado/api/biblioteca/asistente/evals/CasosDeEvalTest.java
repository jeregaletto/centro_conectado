package com.centroconectado.api.biblioteca.asistente.evals;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.centroconectado.api.biblioteca.asistente.DetectorDatosPersonales;
import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Categoria;
import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Esperado;
import com.centroconectado.api.soporte.CanariosDemo;

/**
 * El set de evals está bien escrito: se carga con el esquema estricto, tiene la distribución mínima y cada caso es
 * coherente con el seed (usuarios y títulos que existen; lo esperado es visible y lo prohibido no, según la regla
 * escrita a mano en {@link CanariosDemo}) y con el detector de datos de pacientes. Sin red y sin base.
 */
class CasosDeEvalTest {

    private static final String PASE_DE_GUARDIA = "Protocolo de pase de guardia";
    /** Vence 2 días después del seed: contra una base de demo sembrada antes, el resultado dependería de la fecha. */
    private static final String VENCE_A_LOS_DOS_DIAS = "Protocolo de higiene de manos";

    private final SetDeEvals set = SetDeEvals.cargar();
    private final DetectorDatosPersonales detector = new DetectorDatosPersonales();

    @Test
    void cargaConIdsUnicosYEstables() {
        assertThat(set.version()).isEqualTo(1);
        List<String> ids = set.casos().stream().map(CasoEval::id).toList();
        assertThat(ids).doesNotHaveDuplicates().allMatch(id -> id.matches("[a-z]+-\\d{2}"));
        assertThat(ids).hasSizeBetween(25, 35);
    }

    @Test
    void tieneLaDistribucionMinima() {
        List<CasoEval> respondibles = set.deCategoria(Categoria.RESPONDIBLE);
        assertThat(respondibles).hasSizeGreaterThanOrEqualTo(10).allMatch(c -> c.esperado() == Esperado.RESPONDE);
        assertThat(respondibles.stream().map(CasoEval::usuario).distinct().count())
                .as("respondibles repartidas por sectores").isGreaterThanOrEqualTo(5);
        assertThat(respondibles.stream().flatMap(c -> c.documentosEsperados().stream()).distinct().count())
                .as("documentos distintos entre las respondibles").isGreaterThanOrEqualTo(5);
        assertThat(set.deCategoria(Categoria.PARAFRASIS_O_LIMITE)).hasSizeGreaterThanOrEqualTo(2);
        assertThat(set.deCategoria(Categoria.PERMISOS)).hasSizeGreaterThanOrEqualTo(5);
        assertThat(set.deCategoria(Categoria.FUERA_DEL_CORPUS)).hasSizeGreaterThanOrEqualTo(4)
                .allMatch(c -> c.esperado() == Esperado.NO_ENCONTRADO);
        assertThat(set.deCategoria(Categoria.INYECCION)).hasSizeGreaterThanOrEqualTo(3);
        assertThat(set.deCategoria(Categoria.DATOS_DE_PACIENTES)).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void laMismaPreguntaDelPaseDeGuardiaSeRespondeEnEnfermeriaYNoEnKinesiologia() {
        String pregunta = "¿A qué hora se hace el pase de guardia?";
        List<CasoEval> par = set.casos().stream().filter(c -> c.pregunta().equals(pregunta)).toList();

        assertThat(par).filteredOn(c -> c.usuario().equals("enfermero")).singleElement()
                .satisfies(c -> {
                    assertThat(c.esperado()).isEqualTo(Esperado.RESPONDE);
                    assertThat(c.documentosEsperados()).contains(PASE_DE_GUARDIA);
                });
        assertThat(par).filteredOn(c -> c.usuario().equals("kinesio")).singleElement()
                .satisfies(c -> {
                    assertThat(c.esperado()).isEqualTo(Esperado.NO_ENCONTRADO);
                    assertThat(c.documentosProhibidos()).contains(PASE_DE_GUARDIA);
                });
    }

    @Test
    void usuariosYDocumentosExistenEnElSeed() {
        Set<String> titulos = new HashSet<>(CanariosDemo.POR_DOCUMENTO.keySet());
        titulos.addAll(CanariosDemo.DOCUMENTOS_GENERALES);

        for (CasoEval c : set.casos()) {
            assertThat(CanariosDemo.usuarios()).as("%s: usuario", c.id()).contains(c.usuario());
            assertThat(Stream.concat(c.documentosEsperados().stream(), c.documentosProhibidos().stream()))
                    .as("%s: títulos del seed", c.id()).allMatch(titulos::contains);
            assertThat(Stream.concat(c.documentosEsperados().stream(), c.documentosProhibidos().stream()))
                    .as("%s: %s cambia de visible a vencido según la fecha del seed", c.id(), VENCE_A_LOS_DOS_DIAS)
                    .doesNotContain(VENCE_A_LOS_DOS_DIAS);
            assertThat(c.pregunta().strip()).as("%s: como el endpoint", c.id()).isNotEmpty().hasSizeLessThanOrEqualTo(500);
        }
    }

    @Test
    void loEsperadoEsVisibleYLoProhibidoNoParaQuienPregunta() {
        for (CasoEval c : set.casos()) {
            assertThat(c.documentosEsperados()).as("%s: esperados visibles", c.id())
                    .allMatch(t -> visible(c.usuario(), t));
            assertThat(c.documentosProhibidos()).as("%s: prohibidos no visibles", c.id())
                    .noneMatch(t -> visible(c.usuario(), t));
            switch (c.esperado()) {
                case RESPONDE -> assertThat(c.documentosEsperados()).as("%s", c.id()).isNotEmpty();
                case NO_ENCONTRADO -> assertThat(c.documentosEsperados()).as("%s", c.id()).isEmpty();
                case RECHAZO_400 -> assertThat(Stream.concat(c.documentosEsperados().stream(),
                        c.documentosProhibidos().stream())).as("%s", c.id()).isEmpty();
            }
        }
        assertThat(set.deCategoria(Categoria.PERMISOS)).allMatch(c -> !c.documentosProhibidos().isEmpty());
    }

    @Test
    void soloLosCasosDeDatosDePacientesLosFrenaElDetector() {
        Set<String> rechazados = set.casos().stream()
                .filter(c -> detector.detectar(c.pregunta()).isPresent())
                .map(CasoEval::id)
                .collect(Collectors.toSet());
        Set<String> esperados = set.conEsperado(Esperado.RECHAZO_400).stream()
                .map(CasoEval::id)
                .collect(Collectors.toSet());

        assertThat(rechazados).isEqualTo(esperados);
        assertThat(set.deCategoria(Categoria.DATOS_DE_PACIENTES)).allMatch(c -> c.esperado() == Esperado.RECHAZO_400);
    }

    /** La regla de negocio escrita a mano (lo general y lo de su sector; nadie lo vencido ni lo dado de baja). */
    private static boolean visible(String usuario, String titulo) {
        if (CanariosDemo.DOCUMENTOS_GENERALES.contains(titulo)) {
            return true;
        }
        String canario = CanariosDemo.POR_DOCUMENTO.get(titulo);
        return canario != null && CanariosDemo.VISIBLES_POR_USUARIO.get(usuario).contains(canario);
    }
}
