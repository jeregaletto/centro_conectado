package com.centroconectado.api.ia;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.gemini.GeminiEmbeddings;
import com.centroconectado.api.ia.gemini.GeminiHttp;
import com.centroconectado.api.ia.gemini.GeminiLlm;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Arma los proveedores de IA. Sin API key, los proveedores "no configurados" fallan sin tocar la red. */
@Configuration
public class IaConfig {

    private static final Logger log = LoggerFactory.getLogger(IaConfig.class);

    @Bean
    public ProveedorEmbeddings proveedorEmbeddings(AppProperties props, ObjectMapper json, Clock clock) {
        AppProperties.Gemini gemini = props.asistente().gemini();
        if (!gemini.tieneApiKey()) {
            return new ProveedorEmbeddingsNoConfigurado(gemini.modeloEmbeddings());
        }
        GeminiHttp http = new GeminiHttp(gemini, json, Espera.real(), clock);
        return new GeminiEmbeddings(http, json, gemini.modeloEmbeddings(), politicaConsulta(gemini),
                plazoConsulta(gemini), clock);
    }

    @Bean
    public ProveedorLlm proveedorLlm(AppProperties props, ObjectMapper json, Clock clock) {
        AppProperties.Gemini gemini = props.asistente().gemini();
        if (!gemini.tieneApiKey()) {
            return new ProveedorLlmNoConfigurado();
        }
        GeminiLlm llm = new GeminiLlm(new GeminiHttp(gemini, json, Espera.real(), clock), json,
                gemini.modeloRespuestas(), gemini.modeloRespuestasRespaldo(), politicaConsulta(gemini),
                plazoConsulta(gemini), clock);
        log.info("Modelos de respuesta del asistente, en orden: {}", llm.modelos());
        return llm;
    }

    /** Por modelo: timeout corto y pocos reintentos (alguien está esperando). El plazo total se agrega por llamada. */
    static GeminiHttp.Politica politicaConsulta(AppProperties.Gemini gemini) {
        AppProperties.Gemini.Consulta c = gemini.consulta();
        return new GeminiHttp.Politica(1 + c.reintentos(), Duration.ofMillis(c.esperaInicialMs()),
                Duration.ofSeconds(c.timeoutSegundos()), null);
    }

    static Duration plazoConsulta(AppProperties.Gemini gemini) {
        return Duration.ofSeconds(gemini.consulta().plazoTotalSegundos());
    }
}
