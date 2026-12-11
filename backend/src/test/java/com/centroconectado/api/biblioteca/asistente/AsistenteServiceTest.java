package com.centroconectado.api.biblioteca.asistente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.centroconectado.api.biblioteca.AlcanceDocumentos;
import com.centroconectado.api.biblioteca.dto.FuenteDto;
import com.centroconectado.api.biblioteca.dto.RespuestaAsistenteDto;
import com.centroconectado.api.common.exception.AsistenteNoDisponibleException;
import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.config.AppProperties.AlmacenVectorial;
import com.centroconectado.api.ia.FragmentoDeContexto;
import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorIaException.Motivo;
import com.centroconectado.api.ia.RespuestaLlm;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.soporte.LlmDePrueba;
import com.centroconectado.api.usuarios.Rol;

/** Umbral, validación de citas y alcance, sin base ni red (la búsqueda real se prueba en PermisosAsistenteIT). */
class AsistenteServiceTest {

    private static final ZoneId ZONA = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 12, 11, 10, 0);
    private static final Clock CLOCK = Clock.fixed(AHORA.atZone(ZONA).toInstant(), ZONA);

    private static final UsuarioAutenticado ENFERMERO = new UsuarioAutenticado(4L, "enfermero", Rol.PROFESIONAL, 3L);
    private static final UsuarioAutenticado REFERENTE = new UsuarioAutenticado(3L, "referente.enf", Rol.REFERENTE, 3L);
    private static final UsuarioAutenticado COMUNICACION = new UsuarioAutenticado(2L, "comunicacion", Rol.COMUNICACION, 2L);
    private static final UsuarioAutenticado DIRECCION = new UsuarioAutenticado(1L, "direccion", Rol.DIRECCION, 1L);

    private final EmbeddingsContados embeddings = new EmbeddingsContados();
    private final RecuperadorFijo recuperador = new RecuperadorFijo();
    private final LlmDePrueba llm = new LlmDePrueba();

    @Test
    void siNadaLlegaAlUmbralRespondeNoEncontreSinLlamarAlModelo() {
        recuperador.devolver(fragmento(1, 0.6999), fragmento(2, 0.20));

        RespuestaAsistenteDto r = servicio(0.70, 5).consultar(ENFERMERO, "¿Cuál es el interno de guardia?");

        assertThat(r.encontrado()).isFalse();
        assertThat(r.respuesta()).isEqualTo(AsistenteService.SIN_RESPUESTA);
        assertThat(r.fuentes()).isEmpty();
        assertThat(llm.llamadas()).isEmpty();
        assertThat(embeddings.llamadas).isEqualTo(1);
    }

    @Test
    void sinCandidatosTampocoSeLlamaAlModelo() {
        RespuestaAsistenteDto r = servicio(0.0, 5).consultar(ENFERMERO, "Cualquier cosa");

        assertThat(r.encontrado()).isFalse();
        assertThat(llm.llamadas()).isEmpty();
    }

    @Test
    void elUmbralEsInclusivoYAlModeloSoloLlegaLoQueLoAlcanza() {
        recuperador.devolver(fragmento(1, 0.82), fragmento(2, 0.70), fragmento(3, 0.6999));

        servicio(0.70, 5).consultar(ENFERMERO, "pregunta");

        assertThat(llm.llamadas()).hasSize(1);
        assertThat(llm.llamadas().get(0).pregunta()).isEqualTo("pregunta");
        assertThat(llm.llamadas().get(0).contexto()).extracting(FragmentoDeContexto::id).containsExactly(1L, 2L);
    }

    @Test
    void elAlcanceSaleDelUsuarioAutenticadoYElTopKDeLaConfiguracion() {
        AsistenteService servicio = servicio(0.70, 7);

        servicio.consultar(ENFERMERO, "pregunta");
        assertThat(recuperador.alcances).last().isEqualTo(new AlcanceDocumentos(AHORA, false, 3L));
        assertThat(recuperador.k).isEqualTo(7);
        assertThat(recuperador.modelo).isEqualTo(EmbeddingsContados.MODELO);

        servicio.consultar(REFERENTE, "pregunta");
        assertThat(recuperador.alcances).last().isEqualTo(new AlcanceDocumentos(AHORA, false, 3L));

        servicio.consultar(COMUNICACION, "pregunta");
        assertThat(recuperador.alcances).last().isEqualTo(new AlcanceDocumentos(AHORA, true, 2L));

        servicio.consultar(DIRECCION, "pregunta");
        assertThat(recuperador.alcances).last().isEqualTo(new AlcanceDocumentos(AHORA, true, 1L));
    }

    @Test
    void lasFuentesSonSoloLosFragmentosCitadosQueElModeloRecibioSinRepetir() {
        recuperador.devolver(fragmento(1, 0.9), fragmento(2, 0.8));
        llm.responderCon(contexto -> new RespuestaLlm(true, "  Avisar al interno 214.  ", List.of(99L, 2L, 2L, 1L)));

        RespuestaAsistenteDto r = servicio(0.70, 5).consultar(ENFERMERO, "pregunta");

        assertThat(r.encontrado()).isTrue();
        assertThat(r.respuesta()).isEqualTo("Avisar al interno 214.");
        assertThat(r.fuentes()).containsExactly(
                new FuenteDto(102, "Documento 2", "1.0", 3, "Texto del fragmento 2"),
                new FuenteDto(101, "Documento 1", "1.0", 2, "Texto del fragmento 1"));
    }

    @Test
    void sinUnaCitaValidaNoSeMuestraLoQueRedactoElModelo() {
        recuperador.devolver(fragmento(1, 0.9));
        AsistenteService servicio = servicio(0.70, 5);

        // Cita un fragmento que no recibió (por ejemplo, porque una inyección se lo pidió).
        llm.responderCon(contexto -> new RespuestaLlm(true, "Según el documento secreto...", List.of(99L)));
        assertThat(servicio.consultar(ENFERMERO, "p").respuesta()).isEqualTo(AsistenteService.SIN_RESPUESTA);

        // No cita nada.
        llm.responderCon(contexto -> new RespuestaLlm(true, "Respuesta sin fuente.", List.of()));
        assertThat(servicio.consultar(ENFERMERO, "p").encontrado()).isFalse();

        // Dice que no lo encontró, aunque cite.
        llm.responderCon(contexto -> new RespuestaLlm(false, "No está.", List.of(1L)));
        assertThat(servicio.consultar(ENFERMERO, "p").respuesta()).isEqualTo(AsistenteService.SIN_RESPUESTA);

        // Texto vacío o citas nulas.
        llm.responderCon(contexto -> new RespuestaLlm(true, "   ", List.of(1L)));
        assertThat(servicio.consultar(ENFERMERO, "p").encontrado()).isFalse();
        llm.responderCon(contexto -> new RespuestaLlm(true, "Algo", null));
        assertThat(servicio.consultar(ENFERMERO, "p").fuentes()).isEmpty();
    }

    @Test
    void deshabilitadoResponde503SinLlamarANingunProveedor() {
        AsistenteService servicio = servicio(false, 0.70, 5);

        assertThatThrownBy(() -> servicio.consultar(ENFERMERO, "pregunta"))
                .isInstanceOf(AsistenteNoDisponibleException.class)
                .hasMessage(AsistenteNoDisponibleException.MENSAJE);
        assertThat(embeddings.llamadas).isZero();
        assertThat(recuperador.alcances).isEmpty();
        assertThat(llm.llamadas()).isEmpty();
    }

    @Test
    void siFallanLosEmbeddingsOElModeloResponde503() {
        recuperador.devolver(fragmento(1, 0.9));
        AsistenteService servicio = servicio(0.70, 5);

        embeddings.falla = new ProveedorIaException(Motivo.LIMITE_CUOTA, 429, 4);
        assertThatThrownBy(() -> servicio.consultar(ENFERMERO, "pregunta"))
                .isInstanceOf(AsistenteNoDisponibleException.class)
                .hasMessage(AsistenteNoDisponibleException.MENSAJE);
        assertThat(llm.llamadas()).isEmpty();

        embeddings.falla = null;
        llm.responderCon(contexto -> {
            throw new ProveedorIaException(Motivo.TIMEOUT, 0, 2);
        });
        assertThatThrownBy(() -> servicio.consultar(ENFERMERO, "pregunta"))
                .isInstanceOf(AsistenteNoDisponibleException.class);
    }

    // --- Ayudas ---

    private AsistenteService servicio(double umbral, int topK) {
        return servicio(true, umbral, topK);
    }

    private AsistenteService servicio(boolean habilitado, double umbral, int topK) {
        AppProperties.Gemini gemini = new AppProperties.Gemini(habilitado ? "clave-de-prueba-no-real" : "",
                "http://127.0.0.1:9", EmbeddingsContados.MODELO, 1, 0, 1);
        AppProperties.Asistente asistente = new AppProperties.Asistente(AlmacenVectorial.PGVECTOR, false, false, true,
                new AppProperties.Fragmentos(1000, 200), new AppProperties.Recuperacion(umbral, topK), gemini);
        AppProperties props = new AppProperties(null, false, null, null, null, null, null, asistente);
        return new AsistenteService(new DisponibilidadAsistente(props), embeddings, recuperador, llm, CLOCK, props);
    }

    private static FragmentoRecuperado fragmento(long id, double similitud) {
        return new FragmentoRecuperado(id, 100 + id, "Documento " + id, "1.0", (int) id, "Texto del fragmento " + id,
                similitud);
    }

    /** Búsqueda con resultado fijo que anota con qué alcance la llamaron. */
    private static final class RecuperadorFijo extends RecuperadorFragmentos {

        private final List<AlcanceDocumentos> alcances = new ArrayList<>();
        private List<FragmentoRecuperado> resultado = List.of();
        private String modelo;
        private int k;

        RecuperadorFijo() {
            super(null);
        }

        void devolver(FragmentoRecuperado... fragmentos) {
            resultado = List.of(fragmentos);
        }

        @Override
        public List<FragmentoRecuperado> buscar(float[] consulta, AlcanceDocumentos alcance, String modelo, int k) {
            alcances.add(alcance);
            this.modelo = modelo;
            this.k = k;
            return resultado;
        }
    }

    private static final class EmbeddingsContados implements ProveedorEmbeddings {

        static final String MODELO = "modelo-de-prueba";

        private int llamadas;
        private ProveedorIaException falla;

        @Override
        public String modelo() {
            return MODELO;
        }

        @Override
        public List<float[]> vectorizarDocumentos(String titulo, List<String> textos) {
            throw new UnsupportedOperationException("el asistente solo vectoriza preguntas");
        }

        @Override
        public float[] vectorizarConsulta(String texto) {
            llamadas++;
            if (falla != null) {
                throw falla;
            }
            return new float[DIMENSIONES];
        }
    }
}
