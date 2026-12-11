package com.centroconectado.api.biblioteca.asistente;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Rechaza preguntas con datos de pacientes antes de cualquier llamada externa (ni siquiera se vectorizan): el
 * sistema no maneja datos de pacientes y no los va a mandar a Gemini. Detecta DNI, CUIL/CUIT, número de historia
 * clínica y "paciente" seguido de un nombre propio.
 * <p>
 * Es una barrera, no una garantía: prefiere el falso positivo (un monto de 7 cifras se toma como DNI) y no detecta
 * un nombre suelto sin la palabra "paciente". Por eso la pantalla también avisa que no se escriban datos de pacientes.
 * Devuelve solo el tipo de dato encontrado, nunca el valor: el valor no se guarda ni se loguea.
 */
@Component
public class DetectorDatosPersonales {

    public static final String MENSAJE = "Sacá los datos del paciente de la pregunta (nombre, DNI, CUIL o número de "
            + "historia clínica): el asistente responde sobre los documentos del centro y no puede recibir datos de pacientes.";

    public enum Tipo { CUIL, DNI, HISTORIA_CLINICA, NOMBRE_DE_PACIENTE }

    private record Regla(Tipo tipo, Pattern patron) {
    }

    private static final List<Regla> REGLAS = List.of(
            // 20-12345678-9, 27 12345678 9, 20123456789.
            new Regla(Tipo.CUIL, Pattern.compile("(?<![\\d.])(?:20|23|24|27|30|33|34)[-\\s.]?\\d{8}[-\\s.]?\\d(?![\\d.])")),
            // 12.345.678, 1.234.567, 12345678, 1234567 (no toma internos, horarios ni años).
            new Regla(Tipo.DNI, Pattern.compile("(?<![\\d.])(?:\\d{1,2}\\.\\d{3}\\.\\d{3}|\\d{7,8})(?![\\d.])")),
            // HC 4521, H.C. n° 4521, historia clínica 998877, HC: 12345.
            new Regla(Tipo.HISTORIA_CLINICA, Pattern.compile(
                    "(?iu)(?<!\\p{L})(?:h\\.?\\s?c\\.?|historia\\s+cl[ií]nica)\\s*(?:n(?:[°º]|ro\\.?|[uú]mero)?\\.?\\s*)?[:#]?\\s*\\d{3,}")),
            // "el paciente García", "paciente Juan Pérez" (no "el paciente que llega tarde").
            new Regla(Tipo.NOMBRE_DE_PACIENTE, Pattern.compile("(?u)(?<!\\p{L})[Pp]acientes?\\s+\\p{Lu}\\p{Ll}+")));

    /** El primer tipo de dato personal que aparece en el texto, si hay alguno. */
    public Optional<Tipo> detectar(String texto) {
        if (texto == null || texto.isBlank()) {
            return Optional.empty();
        }
        for (Regla regla : REGLAS) {
            if (regla.patron().matcher(texto).find()) {
                return Optional.of(regla.tipo());
            }
        }
        return Optional.empty();
    }
}
