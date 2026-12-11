package com.centroconectado.api.biblioteca.asistente;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.config.AppProperties.AlmacenVectorial;

/**
 * ¿Puede funcionar el asistente? Hace falta PostgreSQL con pgvector y una API key de Gemini.
 * Si falta algo, el asistente queda deshabilitado y el resto de la aplicación sigue igual.
 */
@Component
public class DisponibilidadAsistente {

    private static final Logger log = LoggerFactory.getLogger(DisponibilidadAsistente.class);

    private final boolean habilitado;

    public DisponibilidadAsistente(AppProperties props) {
        AppProperties.Asistente asistente = props.asistente();
        boolean conVectores = asistente.almacen() == AlmacenVectorial.PGVECTOR;
        boolean conKey = asistente.gemini().tieneApiKey();
        this.habilitado = conVectores && conKey;
        // Solo si hay key o no: nunca su valor.
        log.info("Asistente de la biblioteca: almacén={}, key de Gemini configurada={}, habilitado={}",
                asistente.almacen(), conKey ? "sí" : "no", habilitado ? "sí" : "no");
    }

    public boolean habilitado() {
        return habilitado;
    }
}
