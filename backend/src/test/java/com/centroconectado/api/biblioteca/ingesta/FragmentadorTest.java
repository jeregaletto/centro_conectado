package com.centroconectado.api.biblioteca.ingesta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class FragmentadorTest {

    private final Fragmentador fragmentador = new Fragmentador(200, 60);

    @Test
    void textoVacioONuloNoGeneraFragmentos() {
        assertThat(fragmentador.fragmentar(null)).isEmpty();
        assertThat(fragmentador.fragmentar("")).isEmpty();
        assertThat(fragmentador.fragmentar("  \n\t \r\n ")).isEmpty();
    }

    @Test
    void textoCortoEsUnSoloFragmentoConEspaciosNormalizados() {
        assertThat(fragmentador.fragmentar("  Avisá   al referente.\t Con dos horas.  "))
                .containsExactly("Avisá al referente. Con dos horas.");
    }

    @Test
    void respetaLosSaltosDeLinea() {
        assertThat(fragmentador.fragmentar("Pasos\r\n1. Avisar.\n\n2. Registrar."))
                .containsExactly("Pasos\n1. Avisar.\n2. Registrar.");
    }

    @Test
    void ningunFragmentoSuperaElTamanoYTodasLasOracionesQuedanCubiertas() {
        List<String> oraciones = oraciones(40);
        List<String> fragmentos = fragmentador.fragmentar(String.join(" ", oraciones));

        assertThat(fragmentos).hasSizeGreaterThan(5);
        assertThat(fragmentos).allSatisfy(f -> assertThat(f.length()).isLessThanOrEqualTo(200));
        for (String oracion : oraciones) {
            assertThat(fragmentos).anySatisfy(f -> assertThat(f).contains(oracion));
        }
    }

    @Test
    void fragmentosConsecutivosSeSolapanConLaUltimaOracionDelAnterior() {
        List<String> fragmentos = fragmentador.fragmentar(String.join(" ", oraciones(30)));

        for (int i = 0; i + 1 < fragmentos.size(); i++) {
            String anterior = fragmentos.get(i);
            String ultimaOracion = anterior.substring(anterior.lastIndexOf("Paso "));
            assertThat(fragmentos.get(i + 1)).as("fragmento %d empieza con el final del %d", i + 1, i)
                    .startsWith(ultimaOracion);
        }
    }

    @Test
    void noCortaPalabras() {
        String texto = String.join(" ", oraciones(25));
        Set<String> palabrasOriginales = new HashSet<>(Arrays.asList(texto.split("\\s+")));

        for (String f : fragmentador.fragmentar(texto)) {
            assertThat(palabrasOriginales).containsAll(Arrays.asList(f.split("\\s+")));
        }
    }

    @Test
    void unaOracionMasLargaQueElTamanoSeCortaPorPalabras() {
        String larga = "palabra ".repeat(80).strip() + ".";
        List<String> fragmentos = fragmentador.fragmentar(larga);

        assertThat(fragmentos).hasSizeGreaterThan(1);
        assertThat(fragmentos).allSatisfy(f -> {
            assertThat(f.length()).isLessThanOrEqualTo(200);
            assertThat(f.split(" ")).allMatch(p -> p.equals("palabra") || p.equals("palabra."));
        });
    }

    @Test
    void unaPalabraGiganteSeCortaPorCaracteresSinPerderTexto() {
        String gigante = "x".repeat(450);
        List<String> fragmentos = fragmentador.fragmentar(gigante);

        assertThat(fragmentos).allSatisfy(f -> assertThat(f.length()).isLessThanOrEqualTo(200));
        assertThat(String.join("", fragmentos).replace(" ", "")).contains(gigante);
    }

    @Test
    void esDeterminista() {
        String texto = String.join("\n", oraciones(20));
        assertThat(fragmentador.fragmentar(texto)).isEqualTo(fragmentador.fragmentar(texto));
    }

    @Test
    void validaLaConfiguracion() {
        assertThatThrownBy(() -> new Fragmentador(50, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Fragmentador(1000, 600)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Fragmentador(1000, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    /** "Paso 1: verificar la planilla del turno." ... (unos 40 caracteres cada una). */
    private static List<String> oraciones(int cantidad) {
        List<String> oraciones = new ArrayList<>();
        for (int i = 1; i <= cantidad; i++) {
            oraciones.add("Paso " + i + " verificar la planilla del turno.");
        }
        return oraciones;
    }
}
