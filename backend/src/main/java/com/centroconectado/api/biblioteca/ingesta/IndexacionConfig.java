package com.centroconectado.api.biblioteca.ingesta;

import java.util.concurrent.Executor;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.centroconectado.api.config.AppProperties;

/**
 * Ejecutor de la indexación: un solo hilo, así los documentos se indexan de a uno (no satura la cuota del
 * nivel gratuito de Gemini ni indexa dos veces el mismo documento en paralelo). En los tests es sincrónico.
 */
@Configuration
@EnableAsync
public class IndexacionConfig {

    public static final String EJECUTOR = "indexacionExecutor";

    @Bean(name = EJECUTOR)
    public Executor indexacionExecutor(AppProperties props) {
        if (props.asistente().indexacionSincronica()) {
            return new SyncTaskExecutor();
        }
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("indexacion-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
