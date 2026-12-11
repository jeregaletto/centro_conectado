package com.centroconectado.api.biblioteca.ingesta;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.centroconectado.api.biblioteca.asistente.DisponibilidadAsistente;
import com.centroconectado.api.config.AppProperties;

/**
 * Dispara la indexación sin bloquear a quien edita:
 * <ul>
 *   <li>Después del commit de una edición (AFTER_COMMIT): si la transacción se deshace, no se indexa nada,
 *       y la llamada a Gemini nunca queda dentro de una transacción.</li>
 *   <li>Al arrancar: lo que haya quedado pendiente (el seed, o documentos cargados con el asistente apagado).</li>
 * </ul>
 */
@Component
public class IndexacionAutomatica {

    private static final Logger log = LoggerFactory.getLogger(IndexacionAutomatica.class);

    private final IndexadorDocumentos indexador;
    private final DisponibilidadAsistente disponibilidad;
    private final AppProperties.Asistente config;

    public IndexacionAutomatica(IndexadorDocumentos indexador, DisponibilidadAsistente disponibilidad,
                                AppProperties props) {
        this.indexador = indexador;
        this.disponibilidad = disponibilidad;
        this.config = props.asistente();
    }

    @Async(IndexacionConfig.EJECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void alModificarDocumento(DocumentoModificadoEvent evento) {
        if (!config.indexarAlGuardar() || !disponibilidad.habilitado()) {
            return;
        }
        try {
            indexador.indexar(evento.documentoId());
        } catch (RuntimeException e) {
            log.error("Error inesperado al indexar el documento {}", evento.documentoId(), e);
        }
    }

    @Async(IndexacionConfig.EJECUTOR)
    @EventListener(ApplicationReadyEvent.class)
    public void alArrancar() {
        if (!config.indexarAlArrancar() || !disponibilidad.habilitado()) {
            return;
        }
        try {
            indexador.indexarPendientes();
        } catch (RuntimeException e) {
            log.error("Error inesperado al indexar los documentos pendientes", e);
        }
    }
}
