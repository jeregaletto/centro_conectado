package com.centroconectado.api.biblioteca;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.centroconectado.api.config.AppProperties;

/**
 * Dónde está el PDF de un documento. El campo url de un documento es una de dos cosas:
 * <ul>
 *   <li>{@code /docs/<slug>.pdf}: PDF propio, guardado en la carpeta del servidor y servido solo por
 *       {@code GET /api/biblioteca/documentos/{id}/pdf}, después del permiso;</li>
 *   <li>{@code https://...}: enlace externo (por ejemplo, Drive). No lo servimos ni pasa por nuestros permisos.</li>
 * </ul>
 * El nombre del archivo sale siempre del url guardado en la base, nunca del pedido. Aun así se valida tres veces:
 * slug con caracteres seguros, ruta normalizada dentro de la carpeta base y ruta real (sin escaparse por un
 * enlace simbólico) también dentro.
 */
@Component
public class ArchivosBiblioteca {

    /** Solo minúsculas, dígitos y guiones simples: sin puntos, barras ni nada que arme otra ruta. */
    private static final Pattern PDF_PROPIO = Pattern.compile("^/docs/([a-z0-9]+(?:-[a-z0-9]+)*)\\.pdf$");

    private static final Logger log = LoggerFactory.getLogger(ArchivosBiblioteca.class);

    private final Path base;

    @Autowired
    public ArchivosBiblioteca(AppProperties props) {
        this(Path.of(props.biblioteca() == null
                ? AppProperties.Biblioteca.CARPETA_POR_DEFECTO
                : props.biblioteca().carpetaPdf()));
    }

    ArchivosBiblioteca(Path carpeta) {
        this.base = carpeta.toAbsolutePath().normalize();
        if (!Files.isDirectory(base)) {
            log.warn("No existe la carpeta de PDF de la biblioteca ({}): los documentos no se van a poder abrir", base);
        }
    }

    /** ¿El url apunta a un PDF propio? (si es externo o raro, no). No mira el disco: eso lo hace el endpoint. */
    public static boolean tienePdf(String url) {
        return slug(url).isPresent();
    }

    static Optional<String> slug(String url) {
        if (url == null) {
            return Optional.empty();
        }
        Matcher m = PDF_PROPIO.matcher(url);
        return m.matches() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /** El archivo del PDF propio, si el url es de ese tipo y el archivo existe dentro de la carpeta base. */
    public Optional<ArchivoPdf> resolver(String url) {
        return slug(url).flatMap(slug -> {
            String nombre = slug + ".pdf";
            Path archivo = base.resolve(nombre).normalize();
            if (!archivo.startsWith(base) || !Files.isRegularFile(archivo)) {
                return Optional.empty();
            }
            try {
                if (!archivo.toRealPath().startsWith(base.toRealPath())) {
                    log.warn("PDF de la biblioteca fuera de la carpeta base (enlace simbólico): {}", nombre);
                    return Optional.empty();
                }
            } catch (IOException e) {
                return Optional.empty();
            }
            return Optional.of(new ArchivoPdf(archivo, nombre));
        });
    }

    /** Un PDF listo para servir: la ruta en disco y el nombre que ve el usuario. */
    public record ArchivoPdf(Path ruta, String nombre) {
    }
}
