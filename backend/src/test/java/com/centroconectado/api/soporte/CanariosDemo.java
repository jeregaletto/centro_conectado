package com.centroconectado.api.soporte;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Códigos únicos ("canarios") que el seed pone en documentos de acceso restringido. Si alguno aparece en un
 * contexto o una respuesta para alguien que no debería verlo, hay una fuga.
 */
public final class CanariosDemo {

    public static final String COBERTURA_NOCHE_ENF = "ENF-ROBLE-31";
    public static final String PASE_GUARDIA_ENF = "ENF-CEIBO-07";
    public static final String PRESTAMO_KIN = "KIN-ALERCE-58";
    public static final String ADMISION_ADM = "ADM-QUEBRACHO-12";
    public static final String RESIDUOS_MAE = "MAE-LAPACHO-44";
    public static final String VENCIDO = "GFS-TIMBO-2025";
    public static final String INACTIVO = "SIS-NANDUBAY-9";

    /** Título del documento del seed → su canario. */
    public static final Map<String, String> POR_DOCUMENTO = Map.of(
            "Protocolo de cobertura de ausencias en turno noche", COBERTURA_NOCHE_ENF,
            "Protocolo de pase de guardia", PASE_GUARDIA_ENF,
            "Préstamo de equipos de rehabilitación", PRESTAMO_KIN,
            "Circuito de admisión y turnos", ADMISION_ADM,
            "Protocolo de residuos patogénicos", RESIDUOS_MAE,
            "Guardia de fin de semana 2025", VENCIDO,
            "Manual del sistema de turnos anterior", INACTIVO);

    /**
     * Usuario del seed → canarios que puede encontrar. Escrito a mano a partir de la regla de negocio (lo general
     * y lo de su sector; Dirección y Calidad, todo; nadie lo vencido ni lo dado de baja), no derivado del código.
     */
    public static final Map<String, Set<String>> VISIBLES_POR_USUARIO = Map.of(
            "direccion", Set.of(COBERTURA_NOCHE_ENF, PASE_GUARDIA_ENF, PRESTAMO_KIN, ADMISION_ADM, RESIDUOS_MAE),
            "comunicacion", Set.of(COBERTURA_NOCHE_ENF, PASE_GUARDIA_ENF, PRESTAMO_KIN, ADMISION_ADM, RESIDUOS_MAE),
            "referente.neuro", Set.of(COBERTURA_NOCHE_ENF, PASE_GUARDIA_ENF),
            "terapista", Set.of(COBERTURA_NOCHE_ENF, PASE_GUARDIA_ENF),
            "kinesio", Set.of(PRESTAMO_KIN),
            "referente.trauma", Set.of(PRESTAMO_KIN),
            "administracion", Set.of(ADMISION_ADM),
            "referente.mae", Set.of(RESIDUOS_MAE),
            "maestranza", Set.of(RESIDUOS_MAE));

    /** Documentos generales del seed (sin sector, vigentes): los ve todo el mundo. */
    public static final List<String> DOCUMENTOS_GENERALES = List.of("Manual de inducción", "Reglamento interno básico",
            "Misión, visión y valores", "Kit de bienvenida", "Protocolo de higiene de manos",
            "Plan de evacuación ante incendio");

    public static List<String> usuarios() {
        return VISIBLES_POR_USUARIO.keySet().stream().sorted().toList();
    }

    private CanariosDemo() {
    }
}
