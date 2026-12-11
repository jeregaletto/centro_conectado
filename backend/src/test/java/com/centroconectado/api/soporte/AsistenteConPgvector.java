package com.centroconectado.api.soporte;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Para los *IT: PostgreSQL 16 real con pgvector (la misma imagen del docker-compose), embeddings y modelo falsos.
 * Ningún test llama a Gemini: los proveedores reales quedan reemplazados por {@link EmbeddingsDePrueba} y
 * {@link LlmDePrueba} (@Primary) y, además, el perfil test apunta la URL de Gemini a un puerto cerrado.
 */
@TestConfiguration(proxyBeanMethods = false)
public class AsistenteConPgvector {

    /** Propiedades que habilitan el asistente en los IT (la key es un texto cualquiera: nunca sale a la red). */
    public static final String ALMACEN = "app.asistente.almacen=pgvector";
    public static final String KEY_FICTICIA = "app.asistente.gemini.api-key=clave-de-prueba-no-real";

    @Bean
    @ServiceConnection
    public PostgreSQLContainer<?> postgresConPgvector() {
        return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres"));
    }

    @Bean
    @Primary
    public EmbeddingsDePrueba embeddingsDePrueba() {
        return new EmbeddingsDePrueba();
    }

    @Bean
    @Primary
    public LlmDePrueba llmDePrueba() {
        return new LlmDePrueba();
    }
}
