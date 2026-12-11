package com.centroconectado.api.ia;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.gemini.GeminiEmbeddings;
import com.centroconectado.api.ia.gemini.GeminiHttp;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Arma los proveedores de IA. Sin API key, el proveedor "no configurado" falla sin tocar la red. */
@Configuration
public class IaConfig {

    @Bean
    public ProveedorEmbeddings proveedorEmbeddings(AppProperties props, ObjectMapper json) {
        AppProperties.Gemini gemini = props.asistente().gemini();
        if (!gemini.tieneApiKey()) {
            return new ProveedorEmbeddingsNoConfigurado(gemini.modeloEmbeddings());
        }
        return new GeminiEmbeddings(new GeminiHttp(gemini, json, Espera.real()), json, gemini.modeloEmbeddings());
    }

    /** Todavía sin generación real: si la búsqueda encuentra contexto, el asistente responde 503. */
    @Bean
    public ProveedorLlm proveedorLlm() {
        return new ProveedorLlmNoConfigurado();
    }
}
