package com.centroconectado.api.biblioteca.asistente;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

import com.centroconectado.api.common.exception.DemasiadosIntentosException;
import com.centroconectado.api.config.AppProperties;

class LimiteConsultasTest {

    private static final ZoneId ZONA = ZoneId.of("America/Argentina/Buenos_Aires");

    private final RelojMovil reloj = new RelojMovil(ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, ZONA).toInstant());

    @Test
    void laVentanaPorMinutoEsDeslizante() {
        LimiteConsultas limite = new LimiteConsultas(new AppProperties.Limites(5, 50), reloj);
        for (int i = 0; i < 5; i++) {
            limite.registrar(1L);
            reloj.avanzar(Duration.ofSeconds(10));
        }
        // Van 5 en los últimos 50 s.
        assertThatThrownBy(() -> limite.registrar(1L))
                .isInstanceOf(DemasiadosIntentosException.class).hasMessageContaining("Esperá un minuto");

        reloj.avanzar(Duration.ofSeconds(10)); // 60 s después de la primera: esa ya salió de la ventana.
        assertThatCode(() -> limite.registrar(1L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> limite.registrar(1L)).isInstanceOf(DemasiadosIntentosException.class);
    }

    @Test
    void elRechazoNoCuentaYElLimiteEsPorUsuario() {
        LimiteConsultas limite = new LimiteConsultas(new AppProperties.Limites(2, 50), reloj);
        limite.registrar(1L);
        limite.registrar(1L);
        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> limite.registrar(1L)).isInstanceOf(DemasiadosIntentosException.class);
        }
        assertThatCode(() -> limite.registrar(2L)).doesNotThrowAnyException();

        reloj.avanzar(Duration.ofSeconds(61));
        assertThatCode(() -> {
            limite.registrar(1L);
            limite.registrar(1L);
        }).as("los rechazos de antes no ocuparon lugar").doesNotThrowAnyException();
    }

    @Test
    void elLimiteDiarioSeReiniciaALaMedianocheDelCentro() {
        reloj.fijar(ZonedDateTime.of(2026, 12, 11, 23, 50, 0, 0, ZONA).toInstant());
        LimiteConsultas limite = new LimiteConsultas(new AppProperties.Limites(2, 3), reloj);
        limite.registrar(1L);
        limite.registrar(1L);
        reloj.avanzar(Duration.ofMinutes(2));
        limite.registrar(1L);
        reloj.avanzar(Duration.ofMinutes(2));

        assertThatThrownBy(() -> limite.registrar(1L))
                .isInstanceOf(DemasiadosIntentosException.class).hasMessageContaining("3 preguntas de hoy");

        reloj.fijar(ZonedDateTime.of(2026, 12, 12, 0, 0, 1, 0, ZONA).toInstant());
        assertThatCode(() -> limite.registrar(1L)).doesNotThrowAnyException();
    }

    /** Reloj que avanza a mano. */
    private static final class RelojMovil extends Clock {

        private Instant ahora;

        RelojMovil(Instant inicio) {
            this.ahora = inicio;
        }

        void avanzar(Duration d) {
            ahora = ahora.plus(d);
        }

        void fijar(Instant instante) {
            ahora = instante;
        }

        @Override
        public ZoneId getZone() {
            return ZONA;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Instant instant() {
            return ahora;
        }
    }
}
