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
                new AppProperties.Fragmentos(1000, 200), new AppProperties.Recuperacion(0.7, 5),
                new AppProperties.Limites(5, 50), gemini);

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

    @Test
    void laConfiguracionDeLimitesYConsultasRechazaValoresAbsurdos() {
        assertThat(gemini(KEY).consulta()).isEqualTo(AppProperties.Gemini.Consulta.POR_DEFECTO);
        assertThat(gemini(KEY).toString()).contains("modeloRespuestas=gemini-3.5-flash-lite");

        assertThatThrownBy(() -> new AppProperties.Limites(0, 50)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppProperties.Limites(10, 5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppProperties.Gemini.Consulta(30, 1, 1000, 10))
                .as("plazo total menor que el timeout de una llamada").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppProperties.Gemini.Consulta(0, 1, 1000, 25))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AppProperties.Gemini gemini(String key) {
        return new AppProperties.Gemini(key, "https://generativelanguage.googleapis.com/v1beta", "gemini-embedding-001",
                "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", 15, 3, 2000, null);
    }
}
