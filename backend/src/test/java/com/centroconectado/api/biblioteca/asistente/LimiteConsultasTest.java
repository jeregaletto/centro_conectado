package com.centroconectado.api.biblioteca.asistente;

import static org.assertj.core.api.Assertions.assertThat;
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

    @Test
    void elRetryAfterDelMinutoEsLoQueFaltaParaQueSeLibereUnLugar() {
        LimiteConsultas limite = new LimiteConsultas(new AppProperties.Limites(5, 50), reloj);
        for (int i = 0; i < 5; i++) {
            limite.registrar(1L);
            reloj.avanzar(Duration.ofSeconds(10));
        }
        // La primera fue hace 50 s: se libera un lugar en 10 s.
        assertThat(reintentarEn(limite)).isEqualTo(10);

        reloj.avanzar(Duration.ofMillis(300)); // Faltan 9,7 s: se redondea para arriba.
        assertThat(reintentarEn(limite)).isEqualTo(10);

        reloj.avanzar(Duration.ofMillis(9_200)); // Faltan 0,5 s: nunca menos de 1.
        assertThat(reintentarEn(limite)).isEqualTo(1);

        reloj.avanzar(Duration.ofMillis(500)); // Pasó el minuto: ese lugar ya está libre.
        assertThatCode(() -> limite.registrar(1L)).doesNotThrowAnyException();
    }

    @Test
    void elRetryAfterDelDiaEsHastaLaMedianocheDelCentro() {
        reloj.fijar(ZonedDateTime.of(2026, 12, 11, 23, 50, 0, 0, ZONA).toInstant());
        // 2 por minuto y 2 por día (la configuración exige por-dia ≥ por-minuto): con dos se llega a los dos límites,
        // y el diario se revisa primero, porque es el que más tarda en liberarse.
        LimiteConsultas limite = new LimiteConsultas(new AppProperties.Limites(2, 2), reloj);
        limite.registrar(1L);
        limite.registrar(1L);

        assertThat(reintentarEn(limite)).isEqualTo(10 * 60);

        reloj.fijar(ZonedDateTime.of(2026, 12, 11, 23, 59, 59, 400_000_000, ZONA).toInstant());
        assertThat(reintentarEn(limite)).isEqualTo(1);
    }

    @Test
    void segundosHastaRedondeaParaArribaYNuncaDaMenosDeUno() {
        Instant ahora = reloj.instant();

        assertThat(LimiteConsultas.segundosHasta(ahora.plusSeconds(60), ahora)).isEqualTo(60);
        assertThat(LimiteConsultas.segundosHasta(ahora.plusMillis(1_500), ahora)).isEqualTo(2);
        assertThat(LimiteConsultas.segundosHasta(ahora.plusMillis(1_000), ahora)).isEqualTo(1);
        assertThat(LimiteConsultas.segundosHasta(ahora.plusMillis(1), ahora)).isEqualTo(1);
        assertThat(LimiteConsultas.segundosHasta(ahora, ahora)).isEqualTo(1);
        assertThat(LimiteConsultas.segundosHasta(ahora.minusSeconds(5), ahora)).isEqualTo(1);
    }

    /** Los segundos del Retry-After del 429 que da el próximo intento. */
    private static long reintentarEn(LimiteConsultas limite) {
        try {
            limite.registrar(1L);
        } catch (DemasiadosIntentosException e) {
            return e.getReintentarEnSegundos().orElseThrow();
        }
        throw new AssertionError("se esperaba un 429");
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
