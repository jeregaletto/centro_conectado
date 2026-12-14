package com.centroconectado.api.biblioteca.asistente;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.centroconectado.api.biblioteca.AlcanceDocumentos;
import com.centroconectado.api.biblioteca.dto.FragmentoDto;
import com.centroconectado.api.biblioteca.dto.FragmentosDto;
import com.centroconectado.api.biblioteca.dto.FuenteDto;
import com.centroconectado.api.biblioteca.dto.RespuestaAsistenteDto;
import com.centroconectado.api.common.exception.AsistenteNoDisponibleException;
import com.centroconectado.api.common.exception.CampoInvalidoException;
import com.centroconectado.api.common.exception.DemasiadosIntentosException;
import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorLlm;
import com.centroconectado.api.ia.RespuestaLlm;
import com.centroconectado.api.security.UsuarioAutenticado;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Responde preguntas con los documentos que el usuario puede ver.
 * <p>
 * {@link #preguntar} y {@link #buscarFragmentos} son las puertas de los dos endpoints, con las mismas barreras en
 * este orden y antes de cualquier llamada externa: asistente habilitado (si no, 503) → límite por usuario (429, un
 * solo contador para los dos) → sin datos de pacientes (400).
 * <p>
 * {@link #buscarFragmentos} corta después del paso 3 de abajo: devuelve los fragmentos sin llamar al modelo.
 * <p>
 * {@link #consultar} es el núcleo:
 * <ol>
 *   <li>vectoriza la pregunta;</li>
 *   <li>busca los top-k fragmentos con los permisos dentro del SQL ({@link RecuperadorFragmentos});</li>
 *   <li>descarta los que no llegan al umbral de similitud: si no queda ninguno, responde "no encontré" sin
 *       llamar al modelo (no hay de dónde sacar la respuesta, y así no hay nada que inventar);</li>
 *   <li>le pasa al modelo solo esos fragmentos;</li>
 *   <li>valida las citas: solo cuentan ids que el modelo recibió y las fuentes se arman desde la base. Sin una
 *       cita válida no hay respuesta.</li>
 * </ol>
 * Logs y métricas solo con metadatos: nunca la pregunta, la respuesta ni el texto de los fragmentos.
 * Sin @Transactional a propósito: llama a Gemini y no debe retener una conexión mientras espera.
 */
@Service
public class AsistenteService {

    /** Respuesta fija cuando no hay contexto suficiente o el modelo no puede citar. */
    public static final String SIN_RESPUESTA = "No encontré eso en los documentos del centro.";

    private static final Logger log = LoggerFactory.getLogger(AsistenteService.class);

    private final DisponibilidadAsistente disponibilidad;
    private final ProveedorEmbeddings embeddings;
    private final RecuperadorFragmentos recuperador;
    private final ProveedorLlm llm;
    private final LimiteConsultas limites;
    private final DetectorDatosPersonales detector;
    private final MeterRegistry metricas;
    private final Clock clock;
    private final AppProperties.Recuperacion recuperacion;

    @Autowired
    public AsistenteService(DisponibilidadAsistente disponibilidad, ProveedorEmbeddings embeddings,
                            RecuperadorFragmentos recuperador, ProveedorLlm llm, LimiteConsultas limites,
                            DetectorDatosPersonales detector, MeterRegistry metricas, Clock clock,
                            AppProperties props) {
        this(disponibilidad, embeddings, recuperador, llm, limites, detector, metricas, clock,
                props.asistente().recuperacion());
    }

    /** Para tests que necesitan otro umbral sin levantar otro contexto de Spring. */
    AsistenteService(DisponibilidadAsistente disponibilidad, ProveedorEmbeddings embeddings,
                     RecuperadorFragmentos recuperador, ProveedorLlm llm, LimiteConsultas limites,
                     DetectorDatosPersonales detector, MeterRegistry metricas, Clock clock,
                     AppProperties.Recuperacion recuperacion) {
        this.disponibilidad = disponibilidad;
        this.embeddings = embeddings;
        this.recuperador = recuperador;
        this.llm = llm;
        this.limites = limites;
        this.detector = detector;
        this.metricas = metricas;
        this.clock = clock;
        this.recuperacion = Objects.requireNonNull(recuperacion, "recuperacion");
    }

    /** La pregunta que llega por el endpoint (ya validada: no vacía, hasta 500 caracteres). */
    public RespuestaAsistenteDto preguntar(UsuarioAutenticado usuario, String pregunta) {
        admitir(usuario, pregunta, Canal.PREGUNTAR);
        return consultar(usuario, pregunta.strip());
    }

    /**
     * Solo la búsqueda, para el agente: los fragmentos que recibiría el modelo en {@link #preguntar}, sin llamarlo.
     * Mismas barreras, el mismo límite por usuario (cada búsqueda cuenta como una pregunta) y el mismo
     * {@link #recuperar}: el agente ve exactamente lo que vería el modelo.
     */
    public FragmentosDto buscarFragmentos(UsuarioAutenticado usuario, String pregunta) {
        admitir(usuario, pregunta, Canal.FRAGMENTOS);
        String consulta = pregunta.strip();
        long inicio = System.nanoTime();
        Traza traza = new Traza();
        try {
            List<FragmentoRecuperado> contexto = recuperar(usuario, consulta, traza);
            traza.resultado = contexto.isEmpty() ? "SIN_CONTEXTO" : "CON_CONTEXTO";
            registrarBusqueda(usuario, consulta, traza, inicio);
            return new FragmentosDto(contexto.stream().map(AsistenteService::aFragmentoDto).toList());
        } catch (ProveedorIaException e) {
            traza.resultado = "PROVEEDOR_" + e.getMotivo();
            registrarBusqueda(usuario, consulta, traza, inicio);
            log.warn("Búsqueda de fragmentos sin proveedor: motivo={} status={} intentos={} causa={}",
                    e.getMotivo(), e.getStatusHttp(), e.getIntentos(), e.getCausa());
            throw new AsistenteNoDisponibleException();
        }
    }

    /**
     * Las barreras de los dos endpoints, en este orden y antes de cualquier llamada externa: asistente habilitado
     * (si no, 503) → límite por usuario (429; un solo contador para preguntas y búsquedas) → sin datos de
     * pacientes (400).
     */
    private void admitir(UsuarioAutenticado usuario, String pregunta, Canal canal) {
        if (!disponibilidad.habilitado()) {
            contar(canal, "NO_DISPONIBLE");
            throw new AsistenteNoDisponibleException();
        }
        try {
            limites.registrar(usuario.id());
        } catch (DemasiadosIntentosException e) {
            contar(canal, "LIMITE");
            log.info("Pregunta rechazada por límite: usuario={}", usuario.id());
            throw e;
        }
        Optional<DetectorDatosPersonales.Tipo> dato = detector.detectar(pregunta);
        if (dato.isPresent()) {
            contar(canal, "DATOS_PERSONALES");
            log.info("Pregunta rechazada antes de salir del servidor: usuario={} motivo=DATOS_PERSONALES tipo={} caracteres={}",
                    usuario.id(), dato.get(), pregunta.length());
            throw new CampoInvalidoException("pregunta", DetectorDatosPersonales.MENSAJE);
        }
    }

    /** Núcleo de la consulta, sin límites ni detector (los aplica {@link #preguntar}). */
    public RespuestaAsistenteDto consultar(UsuarioAutenticado usuario, String pregunta) {
        if (!disponibilidad.habilitado()) {
            throw new AsistenteNoDisponibleException();
        }
        long inicio = System.nanoTime();
        Traza traza = new Traza();
        try {
            RespuestaAsistenteDto respuesta = resolver(usuario, pregunta, traza);
            registrar(usuario, pregunta, traza, inicio);
            return respuesta;
        } catch (ProveedorIaException e) {
            traza.resultado = "PROVEEDOR_" + e.getMotivo();
            registrar(usuario, pregunta, traza, inicio);
            log.warn("Asistente sin proveedor: motivo={} status={} intentos={} causa={}",
                    e.getMotivo(), e.getStatusHttp(), e.getIntentos(), e.getCausa());
            throw new AsistenteNoDisponibleException();
        }
    }

    private RespuestaAsistenteDto resolver(UsuarioAutenticado usuario, String pregunta, Traza traza) {
        List<FragmentoRecuperado> contexto = recuperar(usuario, pregunta, traza);
        if (contexto.isEmpty()) {
            traza.resultado = "SIN_CONTEXTO";
            return RespuestaAsistenteDto.sinRespuesta(SIN_RESPUESTA);
        }
        RespuestaLlm respuesta = llm.responder(pregunta,
                contexto.stream().map(FragmentoRecuperado::comoContexto).toList());
        traza.modelo = respuesta.modelo();
        traza.tokensEntrada = respuesta.tokensEntrada();
        traza.tokensSalida = respuesta.tokensSalida();
        RespuestaAsistenteDto dto = conCitasValidas(respuesta, contexto);
        traza.fuentes = dto.fuentes().size();
        traza.resultado = dto.encontrado() ? "RESPONDIDA"
                : respuesta.encontrado() && respuesta.respuesta() != null && !respuesta.respuesta().isBlank()
                        ? "SIN_CITA_VALIDA" : "NO_ENCONTRADA";
        return dto;
    }

    /**
     * Vectoriza la pregunta, busca los top-k con los permisos dentro del SQL y deja solo lo que llega al umbral. Es
     * el mismo paso para los dos endpoints: lo que devuelve es lo que recibe el modelo y lo que ve el agente.
     */
    private List<FragmentoRecuperado> recuperar(UsuarioAutenticado usuario, String pregunta, Traza traza) {
        float[] consulta = embeddings.vectorizarConsulta(pregunta);
        AlcanceDocumentos alcance = AlcanceDocumentos.de(usuario, LocalDateTime.now(clock));
        List<FragmentoRecuperado> candidatos = recuperador.buscar(consulta, alcance, embeddings.modelo(),
                recuperacion.topK());
        List<FragmentoRecuperado> contexto = sobreElUmbral(candidatos);
        traza.candidatos = candidatos;
        traza.sobreUmbral = contexto.size();
        return contexto;
    }

    private static FragmentoDto aFragmentoDto(FragmentoRecuperado f) {
        return new FragmentoDto(f.fragmentoId(), f.documentoId(), f.titulo(), f.version(), f.orden() + 1, f.texto(),
                f.similitud(), f.tienePdf());
    }

    /** De los candidatos (ya filtrados por permisos), solo los que llegan al umbral, inclusive. */
    List<FragmentoRecuperado> sobreElUmbral(List<FragmentoRecuperado> candidatos) {
        return candidatos.stream().filter(f -> f.similitud() >= recuperacion.umbralSimilitud()).toList();
    }

    /**
     * Las citas del modelo se cruzan con lo que recibió: un id inventado o de un fragmento que no estaba en el
     * contexto (por ejemplo, pedido por una inyección en la pregunta) se descarta. Si no queda ninguna cita
     * válida, no se muestra lo que redactó.
     */
    static RespuestaAsistenteDto conCitasValidas(RespuestaLlm respuesta, List<FragmentoRecuperado> contexto) {
        if (respuesta == null || !respuesta.encontrado() || respuesta.respuesta() == null
                || respuesta.respuesta().isBlank()) {
            return RespuestaAsistenteDto.sinRespuesta(SIN_RESPUESTA);
        }
        Map<Long, FragmentoRecuperado> enviados = new LinkedHashMap<>();
        contexto.forEach(f -> enviados.put(f.fragmentoId(), f));
        List<FuenteDto> fuentes = respuesta.fragmentosUsados().stream()
                .distinct()
                .map(enviados::get)
                .filter(Objects::nonNull)
                .map(f -> new FuenteDto(f.documentoId(), f.titulo(), f.version(), f.orden() + 1, f.texto(),
                        f.tienePdf()))
                .toList();
        if (fuentes.isEmpty()) {
            return RespuestaAsistenteDto.sinRespuesta(SIN_RESPUESTA);
        }
        return new RespuestaAsistenteDto(true, respuesta.respuesta().strip(), fuentes);
    }

    /** Una línea de log y las métricas de cada consulta. Solo números, códigos e ids internos. */
    private void registrar(UsuarioAutenticado usuario, String pregunta, Traza traza, long inicio) {
        Duration duracion = Duration.ofNanos(System.nanoTime() - inicio);
        log.info("Consulta al asistente: usuario={} sector={} caracteres={} resultado={} candidatos={} sobreUmbral={} "
                        + "umbral={} similitudes={} documentos={} modelo={} tokensEntrada={} tokensSalida={} fuentes={} ms={}",
                usuario.id(), usuario.sectorId(), pregunta.length(), traza.resultado, traza.candidatos.size(),
                traza.sobreUmbral, recuperacion.umbralSimilitud(), traza.similitudes(), traza.documentos(),
                traza.modelo == null ? "-" : traza.modelo, traza.tokensEntrada, traza.tokensSalida, traza.fuentes,
                duracion.toMillis());
        contar(Canal.PREGUNTAR, traza.resultado);
        metricas.timer("asistente.duracion", "resultado", traza.resultado).record(duracion);
        if (traza.modelo != null) {
            metricas.counter("asistente.tokens", "tipo", "entrada", "modelo", traza.modelo).increment(traza.tokensEntrada);
            metricas.counter("asistente.tokens", "tipo", "salida", "modelo", traza.modelo).increment(traza.tokensSalida);
        }
    }

    /**
     * Una línea de log y las métricas de cada búsqueda de fragmentos. Solo números, códigos e ids internos: nunca
     * la pregunta ni el texto de los fragmentos.
     */
    private void registrarBusqueda(UsuarioAutenticado usuario, String pregunta, Traza traza, long inicio) {
        Duration duracion = Duration.ofNanos(System.nanoTime() - inicio);
        log.info("Búsqueda de fragmentos: usuario={} sector={} caracteres={} resultado={} candidatos={} sobreUmbral={} "
                        + "umbral={} similitudes={} documentos={} ms={}",
                usuario.id(), usuario.sectorId(), pregunta.length(), traza.resultado, traza.candidatos.size(),
                traza.sobreUmbral, recuperacion.umbralSimilitud(), traza.similitudes(), traza.documentos(),
                duracion.toMillis());
        contar(Canal.FRAGMENTOS, traza.resultado);
        metricas.timer("asistente.fragmentos.duracion", "resultado", traza.resultado).record(duracion);
    }

    private void contar(Canal canal, String resultado) {
        metricas.counter(canal.metrica, "resultado", resultado).increment();
    }

    /** Por qué endpoint entró la pregunta: cada uno cuenta en su propia métrica, con los mismos resultados. */
    private enum Canal {
        PREGUNTAR("asistente.consultas"),
        FRAGMENTOS("asistente.fragmentos");

        private final String metrica;

        Canal(String metrica) {
            this.metrica = metrica;
        }
    }

    /** Metadatos de una consulta para el log: nada de texto. */
    private static final class Traza {
        private List<FragmentoRecuperado> candidatos = List.of();
        private int sobreUmbral;
        private String resultado = "ERROR";
        private String modelo;
        private int tokensEntrada;
        private int tokensSalida;
        private int fuentes;

        private String similitudes() {
            return candidatos.stream()
                    .map(f -> String.format(Locale.ROOT, "%.3f", f.similitud()))
                    .toList()
                    .toString();
        }

        /** Id de documento de cada candidato, en el mismo orden que las similitudes (para medir el umbral). */
        private String documentos() {
            return candidatos.stream().map(FragmentoRecuperado::documentoId).toList().toString();
        }
    }
}
