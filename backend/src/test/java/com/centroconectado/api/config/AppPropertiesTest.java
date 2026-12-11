package com.centroconectado.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.centroconectado.api.config.AppProperties.AlmacenVectorial;

class AppPropertiesTest {

    private static final String KEY = "clave-ficticia-que-nunca-debe-imprimirse";

    @Test
    void toStringNoMuestraLaKeyNiAnidadaEnLaConfiguracionDelAsistente() {
        AppProperties.Gemini gemini = gemini(KEY);
        AppProperties.Asistente asistente = new AppProperties.Asistente(AlmacenVectorial.PGVECTOR, true, true, false,
                new AppProperties.Fragmentos(1000, 200), gemini);

        assertThat(gemini.toString()).doesNotContain(KEY).contains("apiKey=***");
        assertThat(asistente.toString()).doesNotContain(KEY);
    }

    @Test
    void laKeyVaciaONulaDeshabilitaYSeIndicaSinValor() {
        assertThat(gemini(null).tieneApiKey()).isFalse();
        assertThat(gemini("   ").tieneApiKey()).isFalse();
        assertThat(gemini("").toString()).contains("apiKey=(vacía)");
    }

    @Test
    void toleraEspaciosYComillasAlrededorDeLaKey() {
        assertThat(gemini("  \"" + KEY + "\"  ").apiKey()).isEqualTo(KEY);
        assertThat(gemini("'" + KEY + "'").apiKey()).isEqualTo(KEY);
        assertThat(gemini(KEY + "\r").apiKey()).isEqualTo(KEY);
    }

    private static AppProperties.Gemini gemini(String key) {
        return new AppProperties.Gemini(key, "https://generativelanguage.googleapis.com/v1beta", "gemini-embedding-001",
                15, 3, 2000);
    }
}
