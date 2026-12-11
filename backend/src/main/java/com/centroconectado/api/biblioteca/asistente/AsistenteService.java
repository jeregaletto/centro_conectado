package com.centroconectado.api.biblioteca.asistente;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.centroconectado.api.biblioteca.AlcanceDocumentos;
import com.centroconectado.api.biblioteca.dto.FuenteDto;
import com.centroconectado.api.biblioteca.dto.RespuestaAsistenteDto;
import com.centroconectado.api.common.exception.AsistenteNoDisponibleException;
import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorLlm;
import com.centroconectado.api.ia.RespuestaLlm;
import com.centroconectado.api.security.UsuarioAutenticado;

/**
 * Responde preguntas con los documentos que el usuario puede ver:
 * <ol>
 *   <li>vectoriza la pregunta;</li>
 *   <li>busca los top-k fragmentos con los permisos dentro del SQL ({@link RecuperadorFragmentos});</li>
 *   <li>descarta los que no llegan al umbral de similitud: si no queda ninguno, responde "no encontré" sin
 *       llamar al modelo (no hay de dónde sacar la respuesta, y así no hay nada que inventar);</li>
 *   <li>le pasa al modelo solo esos fragmentos;</li>
 *   <li>valida las citas: solo cuentan ids que el modelo recibió y las fuentes se arman desde la base. Sin una
 *       cita válida no hay respuesta.</li>
 * </ol>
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
    private final Clock clock;
    private final AppProperties.Recuperacion recuperacion;

    @Autowired
    public AsistenteService(DisponibilidadAsistente disponibilidad, ProveedorEmbeddings embeddings,
                            RecuperadorFragmentos recuperador, ProveedorLlm llm, Clock clock, AppProperties props) {
        this(disponibilidad, embeddings, recuperador, llm, clock, props.asistente().recuperacion());
    }

    /** Para tests que necesitan otro umbral sin levantar otro contexto de Spring. */
    AsistenteService(DisponibilidadAsistente disponibilidad, ProveedorEmbeddings embeddings,
                     RecuperadorFragmentos recuperador, ProveedorLlm llm, Clock clock,
                     AppProperties.Recuperacion recuperacion) {
        this.disponibilidad = disponibilidad;
        this.embeddings = embeddings;
        this.recuperador = recuperador;
        this.llm = llm;
        this.clock = clock;
        this.recuperacion = Objects.requireNonNull(recuperacion, "recuperacion");
    }

    public RespuestaAsistenteDto consultar(UsuarioAutenticado usuario, String pregunta) {
        if (!disponibilidad.habilitado()) {
            throw new AsistenteNoDisponibleException();
        }
        try {
            List<FragmentoRecuperado> contexto = recuperarContexto(usuario, pregunta);
            if (contexto.isEmpty()) {
                return RespuestaAsistenteDto.sinRespuesta(SIN_RESPUESTA);
            }
            RespuestaLlm respuesta = llm.responder(pregunta,
                    contexto.stream().map(FragmentoRecuperado::comoContexto).toList());
            return conCitasValidas(respuesta, contexto);
        } catch (ProveedorIaException e) {
            // Solo metadatos: ni la pregunta ni la key.
            log.warn("Asistente sin proveedor: motivo={} status={} intentos={} causa={}",
                    e.getMotivo(), e.getStatusHttp(), e.getIntentos(), e.getCausa());
            throw new AsistenteNoDisponibleException();
        }
    }

    /**
     * Top-k de lo que el usuario puede ver y, de eso, solo lo que llega al umbral (inclusive). El alcance sale del
     * usuario autenticado; la pregunta no tiene forma de cambiarlo.
     */
    List<FragmentoRecuperado> recuperarContexto(UsuarioAutenticado usuario, String pregunta) {
        float[] consulta = embeddings.vectorizarConsulta(pregunta);
        AlcanceDocumentos alcance = AlcanceDocumentos.de(usuario, LocalDateTime.now(clock));
        return recuperador.buscar(consulta, alcance, embeddings.modelo(), recuperacion.topK()).stream()
                .filter(f -> f.similitud() >= recuperacion.umbralSimilitud())
                .toList();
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
                .map(f -> new FuenteDto(f.documentoId(), f.titulo(), f.version(), f.orden() + 1, f.texto()))
                .toList();
        if (fuentes.isEmpty()) {
            return RespuestaAsistenteDto.sinRespuesta(SIN_RESPUESTA);
        }
        return new RespuestaAsistenteDto(true, respuesta.respuesta().strip(), fuentes);
    }
}
