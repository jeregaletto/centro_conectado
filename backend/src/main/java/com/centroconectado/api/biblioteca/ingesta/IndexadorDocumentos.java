package com.centroconectado.api.biblioteca.ingesta;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.centroconectado.api.biblioteca.Documento;
import com.centroconectado.api.biblioteca.DocumentoRepository;
import com.centroconectado.api.biblioteca.EstadoIndexacion;
import com.centroconectado.api.biblioteca.asistente.DisponibilidadAsistente;
import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;

/**
 * Indexa el texto de un documento: fragmentos + embeddings en documento_fragmentos.
 * <p>
 * Nunca llama a Gemini dentro de una transacción: (1) lee una foto del documento en una transacción corta,
 * (2) fragmenta y pide los embeddings sin transacción, (3) en otra transacción corta bloquea la fila del
 * documento y escribe solo si el texto, el título, la versión y el estado activo siguen iguales a la foto
 * (compare-and-swap). Si alguien editó el documento mientras tanto, se descarta el resultado: esa edición ya
 * dejó el documento PENDIENTE y dispara su propia indexación.
 * <p>
 * Las transacciones son REQUIRES_NEW porque esto también corre en un listener AFTER_COMMIT, donde la
 * transacción original ya terminó.
 */
@Service
public class IndexadorDocumentos {

    public enum Resultado {
        INDEXADO,
        /** No tiene texto: se borran los fragmentos. */
        SIN_CONTENIDO,
        /** Vencido o dado de baja: no se gastan llamadas; queda PENDIENTE para cuando se renueve. */
        NO_VISIBLE,
        /** El proveedor falló: queda en ERROR. */
        ERROR,
        /** El documento cambió mientras se calculaban los embeddings: no se escribe nada. */
        DESCARTADO,
        /** El asistente está deshabilitado (sin pgvector o sin key). */
        NO_DISPONIBLE,
        NO_EXISTE
    }

    private static final Logger log = LoggerFactory.getLogger(IndexadorDocumentos.class);

    private final DocumentoRepository documentos;
    private final FragmentoRepository fragmentos;
    private final ProveedorEmbeddings embeddings;
    private final Fragmentador fragmentador;
    private final DisponibilidadAsistente disponibilidad;
    private final TransactionTemplate tx;
    private final Clock clock;

    public IndexadorDocumentos(DocumentoRepository documentos, FragmentoRepository fragmentos,
                               ProveedorEmbeddings embeddings, Fragmentador fragmentador,
                               DisponibilidadAsistente disponibilidad, PlatformTransactionManager transacciones,
                               Clock clock) {
        this.documentos = documentos;
        this.fragmentos = fragmentos;
        this.embeddings = embeddings;
        this.fragmentador = fragmentador;
        this.disponibilidad = disponibilidad;
        this.tx = new TransactionTemplate(transacciones);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    public Resultado indexar(long documentoId) {
        if (!disponibilidad.habilitado()) {
            return Resultado.NO_DISPONIBLE;
        }
        Foto foto = tx.execute(s -> documentos.findById(documentoId).map(Foto::de).orElse(null));
        if (foto == null) {
            return Resultado.NO_EXISTE;
        }
        LocalDateTime ahora = LocalDateTime.now(clock);

        if (!foto.tieneContenido()) {
            escribirSiNoCambio(foto, d -> {
                fragmentos.borrarDeDocumento(d.getId());
                d.setIndexacion(EstadoIndexacion.SIN_CONTENIDO, null);
            });
            return Resultado.SIN_CONTENIDO;
        }
        if (!foto.visibleEn(ahora)) {
            escribirSiNoCambio(foto, d -> {
                fragmentos.borrarDeDocumento(d.getId());
                d.setIndexacion(EstadoIndexacion.PENDIENTE, null);
            });
            return Resultado.NO_VISIBLE;
        }

        List<String> textos = fragmentador.fragmentar(foto.contenido());
        long inicio = System.nanoTime();
        List<float[]> vectores;
        try {
            vectores = embeddings.vectorizarDocumentos(foto.titulo(), textos);
            if (vectores.size() != textos.size()) {
                throw new ProveedorIaException(ProveedorIaException.Motivo.RESPUESTA_INVALIDA);
            }
        } catch (ProveedorIaException e) {
            escribirSiNoCambio(foto, d -> d.setIndexacion(EstadoIndexacion.ERROR, null));
            log.warn("Indexación fallida: documento={} motivo={} status={} causa={} intentos={}",
                    documentoId, e.getMotivo(), e.getStatusHttp(), e.getCausa(), e.getIntentos());
            return Resultado.ERROR;
        }
        long milis = (System.nanoTime() - inicio) / 1_000_000;

        List<FragmentoRepository.NuevoFragmento> nuevos = new ArrayList<>(textos.size());
        for (int i = 0; i < textos.size(); i++) {
            nuevos.add(new FragmentoRepository.NuevoFragmento(i, textos.get(i), vectores.get(i)));
        }
        String modelo = embeddings.modelo();
        boolean escrito = escribirSiNoCambio(foto, d -> {
            fragmentos.reemplazar(d.getId(), d.getVersion(), modelo, ahora, nuevos);
            d.setIndexacion(EstadoIndexacion.INDEXADO, ahora);
        });
        if (!escrito) {
            log.info("Indexación descartada: documento={} cambió mientras se calculaban los embeddings", documentoId);
            return Resultado.DESCARTADO;
        }
        log.info("Documento indexado: documento={} fragmentos={} modelo={} embeddingsMs={}",
                documentoId, nuevos.size(), modelo, milis);
        return Resultado.INDEXADO;
    }

    /**
     * Indexa todo lo PENDIENTE o en ERROR que esté visible (al arrancar: por ejemplo, el seed). Antes marca
     * como pendiente lo que se haya indexado con otro modelo de embeddings. Secuencial a propósito: no
     * satura la cuota del nivel gratuito.
     */
    public int indexarPendientes() {
        if (!disponibilidad.habilitado()) {
            return 0;
        }
        marcarDesactualizadosPorModelo();
        List<Long> ids = tx.execute(s -> documentos.findIdsParaIndexar(LocalDateTime.now(clock),
                List.of(EstadoIndexacion.PENDIENTE, EstadoIndexacion.ERROR)));
        int indexados = 0;
        for (Long id : ids == null ? List.<Long>of() : ids) {
            if (indexar(id) == Resultado.INDEXADO) {
                indexados++;
            }
        }
        log.info("Indexación de pendientes: {} de {} documentos indexados", indexados, ids == null ? 0 : ids.size());
        return indexados;
    }

    /** Cambió GEMINI_EMBEDDING_MODEL: los vectores viejos no son comparables, se borran y quedan pendientes. */
    public int marcarDesactualizadosPorModelo() {
        String modelo = embeddings.modelo();
        Integer marcados = tx.execute(s -> {
            List<Long> ids = fragmentos.documentosConOtroModelo(modelo);
            for (Long id : ids) {
                fragmentos.borrarDeDocumento(id);
                documentos.findById(id).ifPresent(d -> d.setIndexacion(
                        d.tieneContenido() ? EstadoIndexacion.PENDIENTE : EstadoIndexacion.SIN_CONTENIDO, null));
            }
            return ids.size();
        });
        if (marcados != null && marcados > 0) {
            log.info("Cambio de modelo de embeddings: {} documentos quedan pendientes de reindexar", marcados);
        }
        return marcados == null ? 0 : marcados;
    }

    private boolean escribirSiNoCambio(Foto foto, Consumer<Documento> cambio) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            Documento d = documentos.findByIdParaActualizar(foto.id()).orElse(null);
            if (d == null || !foto.coincideCon(d)) {
                return false;
            }
            cambio.accept(d);
            return true;
        }));
    }

    /** Lo que importa para el índice, leído al empezar. */
    private record Foto(long id, String titulo, String version, String contenido, boolean activo,
                        LocalDateTime vigenteHasta) {

        static Foto de(Documento d) {
            return new Foto(d.getId(), d.getTitulo(), d.getVersion(), d.getContenido(), d.isActivo(),
                    d.getVigenteHasta());
        }

        boolean tieneContenido() {
            return contenido != null && !contenido.isBlank();
        }

        boolean visibleEn(LocalDateTime momento) {
            return activo && !vigenteHasta.isBefore(momento);
        }

        boolean coincideCon(Documento d) {
            return Objects.equals(titulo, d.getTitulo()) && Objects.equals(version, d.getVersion())
                    && Objects.equals(contenido, d.getContenido()) && activo == d.isActivo();
        }
    }
}
