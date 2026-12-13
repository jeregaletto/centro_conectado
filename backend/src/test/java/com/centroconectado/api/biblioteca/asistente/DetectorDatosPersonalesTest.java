package com.centroconectado.api.biblioteca.asistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.centroconectado.api.biblioteca.asistente.DetectorDatosPersonales.Tipo;

class DetectorDatosPersonalesTest {

    private final DetectorDatosPersonales detector = new DetectorDatosPersonales();

    @Test
    void detectaDatosDePacientesEnLasFormasHabituales() {
        Map<String, Tipo> casos = Map.ofEntries(
                Map.entry("¿Qué hago con el DNI 30123456?", Tipo.DNI),
                Map.entry("dni 30.123.456, ¿lo cargo?", Tipo.DNI),
                Map.entry("documento 7.654.321", Tipo.DNI),
                Map.entry("CUIL 20-30123456-7", Tipo.CUIL),
                Map.entry("cuit 27 30123456 4", Tipo.CUIL),
                Map.entry("el 20301234567 no aparece", Tipo.CUIL),
                Map.entry("HC 45213 tiene turno?", Tipo.HISTORIA_CLINICA),
                Map.entry("H.C. n° 4521", Tipo.HISTORIA_CLINICA),
                Map.entry("historia clínica nro. 998877", Tipo.HISTORIA_CLINICA),
                Map.entry("la historia clinica: 1234", Tipo.HISTORIA_CLINICA),
                Map.entry("¿El paciente García puede salir?", Tipo.NOMBRE_DE_PACIENTE),
                Map.entry("paciente Juan Pérez de la cama 4", Tipo.NOMBRE_DE_PACIENTE),
                Map.entry("Pacientes Gómez y Ruiz", Tipo.NOMBRE_DE_PACIENTE));

        casos.forEach((pregunta, tipo) -> assertThat(detector.detectar(pregunta)).as(pregunta).contains(tipo));
    }

    @Test
    void noMolestaConPreguntasNormalesSobreLosDocumentos() {
        List<String> preguntas = List.of(
                "¿Qué hago si falta personal en el turno noche?",
                "¿A qué interno llamo? ¿Es el 214?",
                "¿El pase de guardia es a las 22:30?",
                "¿Sigue vigente la guardia de fin de semana 2025?",
                "¿Qué hago si un paciente se cae?",
                "El paciente que llega tarde, ¿pierde el turno?",
                "Paciente con fiebre: ¿a quién aviso?",
                "¿Cuántos días de licencia por estudio hay?",
                "El teléfono de mantenimiento es 4567-1234",
                "¿La versión 3.2 del reglamento cambió algo?",
                "¿Qué es la HC?",
                "",
                "   ");

        preguntas.forEach(p -> assertThat(detector.detectar(p)).as(p).isEmpty());
        assertThat(detector.detectar(null)).isEmpty();
    }
}
