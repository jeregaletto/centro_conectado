package com.centroconectado.api.biblioteca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Del url guardado al archivo: solo /docs/<slug>.pdf, y siempre dentro de la carpeta base. */
class ArchivosBibliotecaTest {

    @TempDir Path temporal;

    @Test
    void soloReconoceComoPdfPropioUnSlugSeguro() {
        assertThat(ArchivosBiblioteca.tienePdf("/docs/protocolo-de-pase-de-guardia.pdf")).isTrue();
        assertThat(ArchivosBiblioteca.tienePdf("/docs/plan-2025.pdf")).isTrue();

        for (String url : new String[] {
                null, "", "https://drive.google.com/x.pdf", "/docs/../secreto.pdf", "/docs/..%2Fsecreto.pdf",
                "/docs/a/b.pdf", "/docs/a\\b.pdf", "/docs/a.b.pdf", "/docs/Mayusculas.pdf", "/docs/x.PDF",
                "/docs/x.pdf ", "/docs/-x.pdf", "/docs/x--y.pdf", "/docs/.pdf", "docs/x.pdf", "/otra/x.pdf",
                "/docs/x.pdf?y=1", "/docs/x.pdf\n"}) {
            assertThat(ArchivosBiblioteca.tienePdf(url)).as("%s", url).isFalse();
        }
    }

    @Test
    void resuelveDentroDeLaCarpetaYSoloSiElArchivoExiste() throws IOException {
        Path base = Files.createDirectory(temporal.resolve("pdf"));
        Files.writeString(base.resolve("existe.pdf"), "%PDF-1.4");
        Files.writeString(temporal.resolve("afuera.pdf"), "%PDF-1.4");
        ArchivosBiblioteca archivos = new ArchivosBiblioteca(base);

        assertThat(archivos.resolver("/docs/existe.pdf")).hasValueSatisfying(a -> {
            assertThat(a.ruta()).isEqualTo(base.resolve("existe.pdf").toAbsolutePath().normalize());
            assertThat(a.nombre()).isEqualTo("existe.pdf");
        });
        assertThat(archivos.resolver("/docs/no-existe.pdf")).isEmpty();
        assertThat(archivos.resolver("/docs/../afuera.pdf")).isEmpty();
        assertThat(archivos.resolver("https://drive.google.com/existe.pdf")).isEmpty();
    }

    @Test
    void unaCarpetaQueNoEsArchivoTampocoSeSirve() throws IOException {
        Path base = Files.createDirectory(temporal.resolve("pdf"));
        Files.createDirectory(base.resolve("carpeta.pdf"));

        assertThat(new ArchivosBiblioteca(base).resolver("/docs/carpeta.pdf")).isEmpty();
    }

    @Test
    void unEnlaceSimbolicoQueSaleDeLaCarpetaNoSeSirve() throws IOException {
        Path base = Files.createDirectory(temporal.resolve("pdf"));
        Path afuera = Files.writeString(temporal.resolve("secreto.pdf"), "%PDF-1.4");
        try {
            Files.createSymbolicLink(base.resolve("atajo.pdf"), afuera);
        } catch (IOException | UnsupportedOperationException e) {
            // En Windows crear enlaces simbólicos puede requerir permisos de administrador o modo desarrollador.
            assumeTrue(false, "No se pueden crear enlaces simbólicos acá: " + e.getMessage());
        }

        assertThat(new ArchivosBiblioteca(base).resolver("/docs/atajo.pdf")).isEmpty();
    }

    @Test
    void sinCarpetaNoRompeElArranque() {
        ArchivosBiblioteca archivos = new ArchivosBiblioteca(temporal.resolve("no-existe"));

        assertThat(archivos.resolver("/docs/x.pdf")).isEmpty();
    }
}
