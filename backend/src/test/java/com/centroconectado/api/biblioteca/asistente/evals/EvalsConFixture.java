package com.centroconectado.api.biblioteca.asistente.evals;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.centroconectado.api.soporte.LlmDePrueba;

/**
 * Para el nivel 1 de los evals: PostgreSQL 16 con pgvector (la imagen del docker-compose), embeddings reales de
 * Gemini leídos del fixture y el modelo falso. No sale nada a la red.
 */
@TestConfiguration(proxyBeanMethods = false)
public class EvalsConFixture {

    @Bean
    @ServiceConnection
    public PostgreSQLContainer<?> postgresConPgvector() {
        return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres"));
    }

    @Bean
    @Primary
    public EmbeddingsDeFixture embeddingsDeFixture() {
        return new EmbeddingsDeFixture(FixtureEmbeddings.cargar());
    }

    @Bean
    @Primary
    public LlmDePrueba llmDePrueba() {
        return new LlmDePrueba();
    }
}
