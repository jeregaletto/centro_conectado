package com.centroconectado.api.biblioteca.asistente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.centroconectado.api.biblioteca.AlcanceDocumentos;
import com.centroconectado.api.biblioteca.dto.FragmentoDto;
import com.centroconectado.api.biblioteca.dto.FragmentosDto;
import com.centroconectado.api.biblioteca.dto.FuenteDto;
import com.centroconectado.api.biblioteca.dto.RespuestaAsistenteDto;
import com.centroconectado.api.common.exception.AsistenteNoDisponibleException;
import com.centroconectado.api.common.exception.CampoInvalidoException;
import com.centroconectado.api.common.exception.DemasiadosIntentosException;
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

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Barreras de entrada, umbral, validación de citas y alcance, sin base ni red (la búsqueda real se prueba en
 * PermisosAsistenteIT y el endpoint en AsistenteEndpointIT).
 */
class AsistenteServiceTest {

    private static final ZoneId ZONA = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 12, 11, 10, 0);
    private static final Clock CLOCK = Clock.fixed(AHORA.atZone(ZONA).toInstant(), ZONA);

    private static final UsuarioAutenticado ENFERMERO = new UsuarioAutenticado(4L, "terapista", Rol.PROFESIONAL, 3L);
    private static final UsuarioAutenticado REFERENTE = new UsuarioAutenticado(3L, "referente.neuro", Rol.REFERENTE, 3L);
    private static final UsuarioAutenticado COMUNICACION = new UsuarioAutenticado(2L, "comunicacion", Rol.COMUNICACION, 2L);
    private static final UsuarioAutenticado DIRECCION = new UsuarioAutenticado(1L, "direccion", Rol.DIRECCION, 1L);

    private static final int POR_MINUTO = 5;

    private final EmbeddingsContados embeddings = new EmbeddingsContados();
    private final RecuperadorFijo recuperador = new RecuperadorFijo();
    private final LlmDePrueba llm = new LlmDePrueba();
    private final SimpleMeterRegistry metricas = new SimpleMeterRegistry();

    // --- preguntar(): las barreras antes de salir del servidor ---

    @Test
    void unaPreguntaConDatosDePacienteSeRechazaEnSuCampoSinNingunaLlamadaExterna() {
        AsistenteService servicio = servicio(0.70, 5);

        assertThatThrownBy(() -> servicio.preguntar(ENFERMERO, "¿Qué hago con el paciente García, DNI 30.123.456?"))
                .isInstanceOfSatisfying(CampoInvalidoException.class, e -> assertThat(e.getCampos())
                        .containsEntry("pregunta", DetectorDatosPersonales.MENSAJE));
        assertThat(embeddings.llamadas).isZero();
        assertThat(recuperador.alcances).isEmpty();
        assertThat(llm.llamadas()).isEmpty();
        assertThat(contadas("DATOS_PERSONALES")).isEqualTo(1);
    }

    @Test
    void pasadoElLimitePorMinutoResponde429SinVectorizar() {
        AsistenteService servicio = servicio(0.70, 5);
        for (int i = 0; i < POR_MINUTO; i++) {
            servicio.preguntar(ENFERMERO, "pregunta " + i);
        }

        assertThatThrownBy(() -> servicio.preguntar(ENFERMERO, "una más"))
                .isInstanceOf(DemasiadosIntentosException.class)
                .hasMessageContaining("Esperá un minuto");
        assertThat(embeddings.llamadas).isEqualTo(POR_MINUTO);
        assertThat(contadas("LIMITE")).isEqualTo(1);
        assertThat(contadas("SIN_CONTEXTO")).isEqualTo(POR_MINUTO);

        // El límite es por usuario: otro puede seguir preguntando.
        servicio.preguntar(REFERENTE, "pregunta");
        assertThat(embeddings.llamadas).isEqualTo(POR_MINUTO + 1);
    }

    @Test
    void deshabilitadoNiSiquieraGastaElLimite() {
        AsistenteService servicio = servicio(false, 0.70, 5);
        for (int i = 0; i < POR_MINUTO + 2; i++) {
            assertThatThrownBy(() -> servicio.preguntar(ENFERMERO, "pregunta"))
                    .isInstanceOf(AsistenteNoDisponibleException.class);
        }
        assertThat(contadas("NO_DISPONIBLE")).isEqualTo(POR_MINUTO + 2);
        assertThat(contadas("LIMITE")).isZero();
    }

    @Test
    void laPreguntaLlegaAlModeloSinEspaciosDeMasYQuedaRegistradoElResultado() {
        recuperador.devolver(fragmento(1, 0.9));
        llm.responderCon(contexto -> new RespuestaLlm(true, "Sí.", List.of(1L), "modelo-x", 1200, 80));

        servicio(0.70, 5).preguntar(ENFERMERO, "   ¿Dónde está el carro de paro?   ");

        assertThat(llm.llamadas().get(0).pregunta()).isEqualTo("¿Dónde está el carro de paro?");
        assertThat(contadas("RESPONDIDA")).isEqualTo(1);
        assertThat(metricas.counter("asistente.tokens", "tipo", "entrada", "modelo", "modelo-x").count()).isEqualTo(1200);
        assertThat(metricas.counter("asistente.tokens", "tipo", "salida", "modelo", "modelo-x").count()).isEqualTo(80);
    }

    // --- consultar(): umbral, citas, alcance y fallas ---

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
                new FuenteDto(102, "Documento 2", "1.0", 3, "Texto del fragmento 2", true),
                new FuenteDto(101, "Documento 1", "1.0", 2, "Texto del fragmento 1", true));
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

    // --- buscarFragmentos(): lo que recibiría el modelo, sin llamarlo ---

    @Test
    void losFragmentosSonLosQueLleganAlUmbralConElAlcanceDelUsuarioYSinLlamarAlModelo() {
        recuperador.devolver(fragmento(1, 0.82), fragmento(2, 0.70), fragmento(3, 0.6999));

        FragmentosDto r = servicio(0.70, 7).buscarFragmentos(ENFERMERO, "  ¿Dónde está el carro de paro?  ");

        assertThat(r.fragmentos()).containsExactly(
                new FragmentoDto(1, 101, "Documento 1", "1.0", 2, "Texto del fragmento 1", 0.82, true),
                new FragmentoDto(2, 102, "Documento 2", "1.0", 3, "Texto del fragmento 2", 0.70, true));
        assertThat(recuperador.alcances).containsExactly(new AlcanceDocumentos(AHORA, false, 3L));
        assertThat(recuperador.k).isEqualTo(7);
        assertThat(embeddings.llamadas).isEqualTo(1);
        assertThat(llm.llamadas()).isEmpty();
        assertThat(contadasFragmentos("CON_CONTEXTO")).isEqualTo(1);
        assertThat(metricas.find("asistente.consultas").counters()).as("no se mezcla con las preguntas").isEmpty();
    }

    @Test
    void elAgenteVeLosMismosFragmentosQueRecibiriaElModelo() {
        recuperador.devolver(fragmento(1, 0.9), fragmento(2, 0.75), fragmento(3, 0.5));
        llm.responderCon(contexto -> new RespuestaLlm(true, "Sí.", List.of(1L)));
        AsistenteService servicio = servicio(0.70, 5);

        servicio.preguntar(ENFERMERO, "pregunta");
        FragmentosDto paraElAgente = servicio.buscarFragmentos(ENFERMERO, "pregunta");

        List<Long> alModelo = llm.llamadas().get(0).contexto().stream().map(FragmentoDeContexto::id).toList();
        assertThat(paraElAgente.fragmentos()).extracting(FragmentoDto::fragmentoId)
                .containsExactlyElementsOf(alModelo)
                .containsExactly(1L, 2L);
    }

    @Test
    void sinNadaSobreElUmbralLaListaVieneVacia() {
        recuperador.devolver(fragmento(1, 0.6999), fragmento(2, 0.20));

        FragmentosDto r = servicio(0.70, 5).buscarFragmentos(ENFERMERO, "¿Cuál es el interno de guardia?");

        assertThat(r.fragmentos()).isEmpty();
        assertThat(contadasFragmentos("SIN_CONTEXTO")).isEqualTo(1);
    }

    @Test
    void unaBusquedaConDatosDePacienteSeRechazaEnSuCampoSinNingunaLlamadaExterna() {
        AsistenteService servicio = servicio(0.70, 5);

        assertThatThrownBy(() -> servicio.buscarFragmentos(ENFERMERO, "¿Qué hago con el paciente García, DNI 30.123.456?"))
                .isInstanceOfSatisfying(CampoInvalidoException.class, e -> assertThat(e.getCampos())
                        .containsEntry("pregunta", DetectorDatosPersonales.MENSAJE));
        assertThat(embeddings.llamadas).isZero();
        assertThat(recuperador.alcances).isEmpty();
        assertThat(contadasFragmentos("DATOS_PERSONALES")).isEqualTo(1);
        assertThat(contadas("DATOS_PERSONALES")).isZero();
    }

    @Test
    void preguntasYBusquedasGastanElMismoLimite() {
        AsistenteService servicio = servicio(0.70, 5);
        for (int i = 0; i < 3; i++) {
            servicio.preguntar(ENFERMERO, "pregunta " + i);
        }
        for (int i = 0; i < 2; i++) {
            servicio.buscarFragmentos(ENFERMERO, "búsqueda " + i);
        }

        // Reloj fijo: las 5 fueron en el mismo instante, así que el lugar se libera en 60 s, para los dos.
        assertThatThrownBy(() -> servicio.buscarFragmentos(ENFERMERO, "una más"))
                .isInstanceOfSatisfying(DemasiadosIntentosException.class,
                        e -> assertThat(e.getReintentarEnSegundos()).hasValue(60))
                .hasMessageContaining("Esperá un minuto");
        assertThatThrownBy(() -> servicio.preguntar(ENFERMERO, "una más"))
                .isInstanceOfSatisfying(DemasiadosIntentosException.class,
                        e -> assertThat(e.getReintentarEnSegundos()).hasValue(60))
                .hasMessageContaining("Esperá un minuto");
        assertThat(embeddings.llamadas).isEqualTo(POR_MINUTO);
        assertThat(contadasFragmentos("LIMITE")).isEqualTo(1);
        assertThat(contadas("LIMITE")).isEqualTo(1);

        // El límite es por usuario: otro puede seguir buscando.
        servicio.buscarFragmentos(REFERENTE, "búsqueda");
        assertThat(embeddings.llamadas).isEqualTo(POR_MINUTO + 1);
    }

    @Test
    void deshabilitadoLaBusquedaResponde503SinGastarElLimiteNiLlamarANadie() {
        AsistenteService servicio = servicio(false, 0.70, 5);
        for (int i = 0; i < POR_MINUTO + 2; i++) {
            assertThatThrownBy(() -> servicio.buscarFragmentos(ENFERMERO, "pregunta"))
                    .isInstanceOf(AsistenteNoDisponibleException.class);
        }
        assertThat(contadasFragmentos("NO_DISPONIBLE")).isEqualTo(POR_MINUTO + 2);
        assertThat(contadasFragmentos("LIMITE")).isZero();
        assertThat(embeddings.llamadas).isZero();
    }

    @Test
    void siFallanLosEmbeddingsLaBusquedaResponde503() {
        embeddings.falla = new ProveedorIaException(Motivo.LIMITE_CUOTA, 429, 4);

        assertThatThrownBy(() -> servicio(0.70, 5).buscarFragmentos(ENFERMERO, "pregunta"))
                .isInstanceOf(AsistenteNoDisponibleException.class)
                .hasMessage(AsistenteNoDisponibleException.MENSAJE);
        assertThat(recuperador.alcances).isEmpty();
        assertThat(contadasFragmentos("PROVEEDOR_LIMITE_CUOTA")).isEqualTo(1);
    }

    @Test
    void niElLogNiLasMetricasDeLaBusquedaLlevanElTextoDeLaPreguntaNiDeLosFragmentos() {
        String pregunta = "¿Cada cuánto se cambia el filtro de la heladera azul?";
        recuperador.devolver(new FragmentoRecuperado(1, 101, "Documento 1", "1.0", 0,
                "El filtro de la heladera azul se cambia los martes.", 0.9, true));
        AsistenteService servicio = servicio(0.70, 5);
        ListAppender<ILoggingEvent> logs = escucharLogs();
        try {
            // 1: con resultado. 2: dato de paciente. 3: falla el proveedor. 4 y 5: completan el cupo. 6: límite.
            servicio.buscarFragmentos(ENFERMERO, pregunta);
            assertThatThrownBy(() -> servicio.buscarFragmentos(ENFERMERO, pregunta + " Paciente García, DNI 30.123.456"))
                    .isInstanceOf(CampoInvalidoException.class);
            embeddings.falla = new ProveedorIaException(Motivo.TIMEOUT, 0, 2);
            assertThatThrownBy(() -> servicio.buscarFragmentos(ENFERMERO, pregunta))
                    .isInstanceOf(AsistenteNoDisponibleException.class);
            embeddings.falla = null;
            servicio.buscarFragmentos(ENFERMERO, pregunta);
            servicio.buscarFragmentos(ENFERMERO, pregunta);
            assertThatThrownBy(() -> servicio.buscarFragmentos(ENFERMERO, pregunta))
                    .isInstanceOf(DemasiadosIntentosException.class);
        } finally {
            ((Logger) LoggerFactory.getLogger(AsistenteService.class)).detachAppender(logs);
        }

        List<String> mensajes = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(mensajes)
                .anyMatch(m -> m.startsWith("Búsqueda de fragmentos:"))
                .anyMatch(m -> m.contains("motivo=DATOS_PERSONALES"))
                .anyMatch(m -> m.startsWith("Búsqueda de fragmentos sin proveedor:"))
                .anyMatch(m -> m.startsWith("Pregunta rechazada por límite:"))
                .allSatisfy(m -> assertThat(sinTexto(m)).as(m).isTrue());
        assertThat(metricas.getMeters()).extracting(m -> m.getId().getName())
                .contains("asistente.fragmentos", "asistente.fragmentos.duracion");
        assertThat(metricas.getMeters()).flatExtracting(m -> m.getId().getTags()).extracting(Tag::getValue)
                .allSatisfy(v -> assertThat(sinTexto(v)).as(v).isTrue());
    }

    // --- Ayudas ---

    /** Ninguna palabra de la pregunta, del fragmento ni del dato de paciente de los tests de logs. */
    private static boolean sinTexto(String s) {
        String t = s.toLowerCase(Locale.ROOT);
        return List.of("filtro", "heladera", "martes", "cuánto", "garcía", "30.123.456").stream().noneMatch(t::contains);
    }

    private static ListAppender<ILoggingEvent> escucharLogs() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(AsistenteService.class)).addAppender(appender);
        return appender;
    }

    private double contadasFragmentos(String resultado) {
        return metricas.counter("asistente.fragmentos", "resultado", resultado).count();
    }

    private AsistenteService servicio(double umbral, int topK) {
        return servicio(true, umbral, topK);
    }

    private AsistenteService servicio(boolean habilitado, double umbral, int topK) {
        AppProperties.Gemini gemini = new AppProperties.Gemini(habilitado ? "clave-de-prueba-no-real" : "",
                "http://127.0.0.1:9", EmbeddingsContados.MODELO, "modelo-respuestas", "", 1, 0, 1, null);
        AppProperties.Asistente asistente = new AppProperties.Asistente(AlmacenVectorial.PGVECTOR, false, false, true,
                new AppProperties.Fragmentos(1000, 200), new AppProperties.Recuperacion(umbral, topK),
                new AppProperties.Limites(POR_MINUTO, 50), gemini);
        AppProperties props = new AppProperties(null, false, null, null, null, null, null, asistente, null);
        return new AsistenteService(new DisponibilidadAsistente(props), embeddings, recuperador, llm,
                new LimiteConsultas(props, CLOCK), new DetectorDatosPersonales(), metricas, CLOCK, props);
    }

    private double contadas(String resultado) {
        return metricas.counter("asistente.consultas", "resultado", resultado).count();
    }

    private static FragmentoRecuperado fragmento(long id, double similitud) {
        return new FragmentoRecuperado(id, 100 + id, "Documento " + id, "1.0", (int) id, "Texto del fragmento " + id,
                similitud, true);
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
