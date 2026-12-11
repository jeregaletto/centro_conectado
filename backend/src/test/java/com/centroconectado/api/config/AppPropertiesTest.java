package com.centroconectado.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.centroconectado.api.config.AppProperties.AlmacenVectorial;

class AppPropertiesTest {

    private static final String KEY = "clave-ficticia-que-nunca-debe-imprimirse";

    @Test
    void toStringNoMuestraLaKeyNiAnidadaEnLaConfiguracionDelAsistente() {
        AppProperties.Gemini gemini = gemini(KEY);
        AppProperties.Asistente asistente = new AppProperties.Asistente(AlmacenVectorial.PGVECTOR, true, true, false,
                new AppProperties.Fragmentos(1000, 200), new AppProperties.Recuperacion(0.7, 5), gemini);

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

    @Test
    void unUmbralOUnTopKFueraDeRangoCortaElArranque() {
        assertThat(new AppProperties.Recuperacion(0, 1).umbralSimilitud()).isZero();
        assertThat(new AppProperties.Recuperacion(1, AppProperties.Recuperacion.TOP_K_MAXIMO).topK()).isEqualTo(20);

        assertThatThrownBy(() -> new AppProperties.Recuperacion(70, 5))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("umbral-similitud");
        assertThatThrownBy(() -> new AppProperties.Recuperacion(-0.1, 5))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("umbral-similitud");
        assertThatThrownBy(() -> new AppProperties.Recuperacion(Double.NaN, 5))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("umbral-similitud");
        assertThatThrownBy(() -> new AppProperties.Recuperacion(0.7, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("top-k");
        assertThatThrownBy(() -> new AppProperties.Recuperacion(0.7, 21))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("top-k");
    }

    private static AppProperties.Gemini gemini(String key) {
        return new AppProperties.Gemini(key, "https://generativelanguage.googleapis.com/v1beta", "gemini-embedding-001",
                15, 3, 2000);
    }
}
