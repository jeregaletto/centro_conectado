package com.centroconectado.api.seed;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.agenda.Evento;
import com.centroconectado.api.config.DemoProperties;
import com.centroconectado.api.agenda.EventoRepository;
import com.centroconectado.api.agenda.TipoEvento;
import com.centroconectado.api.avisos.Aviso;
import com.centroconectado.api.avisos.AvisoRepository;
import com.centroconectado.api.avisos.TipoAviso;
import com.centroconectado.api.biblioteca.CategoriaDocumento;
import com.centroconectado.api.biblioteca.Documento;
import com.centroconectado.api.biblioteca.DocumentoRepository;
import com.centroconectado.api.biblioteca.EstadoIndexacion;
import com.centroconectado.api.buzon.MensajeBuzon;
import com.centroconectado.api.buzon.MensajeBuzonRepository;
import com.centroconectado.api.buzon.TipoMensaje;
import com.centroconectado.api.pedidos.EstadoPedido;
import com.centroconectado.api.pedidos.Pedido;
import com.centroconectado.api.pedidos.PedidoMovimiento;
import com.centroconectado.api.pedidos.PedidoMovimientoRepository;
import com.centroconectado.api.pedidos.PedidoRepository;
import com.centroconectado.api.pedidos.Prioridad;
import com.centroconectado.api.pedidos.TipoPedido;
import com.centroconectado.api.puesto.Frecuencia;
import com.centroconectado.api.puesto.TareaPuesto;
import com.centroconectado.api.puesto.TareaPuestoRepository;
import com.centroconectado.api.usuarios.AQuienAcudir;
import com.centroconectado.api.usuarios.AQuienAcudirRepository;
import com.centroconectado.api.usuarios.AccionFacultad;
import com.centroconectado.api.usuarios.FacultadAuditoria;
import com.centroconectado.api.usuarios.FacultadAuditoriaRepository;
import com.centroconectado.api.usuarios.FacultadPublicacion;
import com.centroconectado.api.usuarios.Rol;
import com.centroconectado.api.usuarios.Sector;
import com.centroconectado.api.usuarios.SectorRepository;
import com.centroconectado.api.usuarios.TipoArea;
import com.centroconectado.api.usuarios.Usuario;
import com.centroconectado.api.usuarios.UsuarioFacultad;
import com.centroconectado.api.usuarios.UsuarioFacultadRepository;
import com.centroconectado.api.usuarios.UsuarioRepository;

/**
 * Datos de demo. Corre solo si app.seed=true y la base está vacía.
 * Todos los usuarios demo usan la contraseña: Centro2026!
 *
 * <p>Aparte, cada vez que arranca (también con la base ya cargada) guarda en cada área el hash BCrypt del código de
 * acceso de la demo (app.demo.codigo-acceso-area). El código nunca entra por Flyway.
 */
@Component
@ConditionalOnProperty(prefix = "app", name = "seed", havingValue = "true")
public class DataSeeder implements ApplicationRunner {

    public static final String PASSWORD_DEMO = "Centro2026!";
    /** Cuántos miércoles de reunión del equipo de gestión carga el seed (la Agenda no tiene recurrencia). */
    public static final int SEMANAS_REUNION_GESTION = 8;
    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);
    /** Descripción de las tareas de ejemplo: no son tareas reales del Centro. */
    private static final String MUESTRA = "Tarea de muestra de la demo.";

    private final SectorRepository sectorRepository;
    private final UsuarioRepository usuarioRepository;
    private final AvisoRepository avisoRepository;
    private final EventoRepository eventoRepository;
    private final TareaPuestoRepository tareaRepository;
    private final PedidoRepository pedidoRepository;
    private final PedidoMovimientoRepository movimientoRepository;
    private final MensajeBuzonRepository buzonRepository;
    private final DocumentoRepository documentoRepository;
    private final AQuienAcudirRepository aQuienAcudirRepository;
    private final UsuarioFacultadRepository facultadRepository;
    private final FacultadAuditoriaRepository facultadAuditoriaRepository;
    private final PasswordEncoder passwordEncoder;
    private final DemoProperties demo;
    private final Clock clock;

    public DataSeeder(SectorRepository sectorRepository, UsuarioRepository usuarioRepository,
                      AvisoRepository avisoRepository, EventoRepository eventoRepository,
                      TareaPuestoRepository tareaRepository, PedidoRepository pedidoRepository,
                      PedidoMovimientoRepository movimientoRepository, MensajeBuzonRepository buzonRepository,
                      DocumentoRepository documentoRepository, AQuienAcudirRepository aQuienAcudirRepository,
                      UsuarioFacultadRepository facultadRepository,
                      FacultadAuditoriaRepository facultadAuditoriaRepository,
                      PasswordEncoder passwordEncoder, DemoProperties demo, Clock clock) {
        this.sectorRepository = sectorRepository;
        this.usuarioRepository = usuarioRepository;
        this.avisoRepository = avisoRepository;
        this.eventoRepository = eventoRepository;
        this.tareaRepository = tareaRepository;
        this.pedidoRepository = pedidoRepository;
        this.movimientoRepository = movimientoRepository;
        this.buzonRepository = buzonRepository;
        this.documentoRepository = documentoRepository;
        this.aQuienAcudirRepository = aQuienAcudirRepository;
        this.facultadRepository = facultadRepository;
        this.facultadAuditoriaRepository = facultadAuditoriaRepository;
        this.passwordEncoder = passwordEncoder;
        this.demo = demo;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (usuarioRepository.count() > 0) {
            log.info("Seed omitido: la base ya tiene usuarios");
            completarCodigosDeAcceso();
            return;
        }
        LocalDateTime ahora = LocalDateTime.now(clock);
        LocalDate hoy = ahora.toLocalDate();
        String hash = passwordEncoder.encode(PASSWORD_DEMO);

        // --- Áreas: las 20 del PDF de indicaciones (13 asistenciales y 7 de conducción, docencia y apoyo) ---
        Map<String, Sector> s = new HashMap<>();
        int orden = 0;
        // Servicios asistenciales
        area(s, "NEURO_ADULTOS", "Neurorehabilitación · Adultos", "Neurorehabilitación", null, TipoArea.ASISTENCIAL, ++orden);
        area(s, "NEURO_PEDIATRICA", "Neurorehabilitación · Pediátrica", "Neurorehabilitación", "De 45 días a 16 años", TipoArea.ASISTENCIAL, ++orden);
        area(s, "NEUROCIENCIAS", "Neurociencias cognitivas", null,
                "Rehabilitación y evaluaciones neurocognitivas, área cerebral tecnológica", TipoArea.ASISTENCIAL, ++orden);
        area(s, "TEA_DESARROLLO", "Autismo y desafíos del desarrollo", "Autismo e inclusión escolar", null, TipoArea.ASISTENCIAL, ++orden);
        area(s, "INCLUSION_ESCOLAR", "Apoyo a la inclusión escolar", "Autismo e inclusión escolar", null, TipoArea.ASISTENCIAL, ++orden);
        area(s, "EVAL_DESARROLLO", "Evaluaciones del desarrollo", "Autismo e inclusión escolar", null, TipoArea.ASISTENCIAL, ++orden);
        area(s, "CENTRO_DE_DIA", "Centro de Día", "CDD y CET", "Desde los 14 años", TipoArea.ASISTENCIAL, ++orden);
        area(s, "CET", "Centro Educativo Terapéutico", "CDD y CET", "De 6 a 24 años", TipoArea.ASISTENCIAL, ++orden);
        area(s, "CARDIOLOGIA", "Cardiología", "Reh. física y consultorios",
                "Consultorio, rehabilitación cardiopulmonar y estudios", TipoArea.ASISTENCIAL, ++orden);
        area(s, "TRAUMATOLOGIA", "Traumatología", "Reh. física y consultorios",
                "Consultorio, fisioterapia y rehabilitación, ejercicio físico adaptado, rehabilitación funcional y deportiva, kinefilaxia",
                TipoArea.ASISTENCIAL, ++orden);
        area(s, "SUELO_PELVICO", "Suelo pélvico", "Reh. física y consultorios", null, TipoArea.ASISTENCIAL, ++orden);
        area(s, "OTROS_CONSULTORIOS", "Otros consultorios", "Reh. física y consultorios",
                "Neuroortopedia, ginecología, isocinesia, ondas de choque y drenaje linfático", TipoArea.ASISTENCIAL, ++orden);
        area(s, "LAB_BIOMECANICO", "Laboratorio biomecánico", null,
                "Marcha, carrera en cinta, baropodometría, ATM y otros estudios", TipoArea.ASISTENCIAL, ++orden);
        // Conducción y docencia: las asigna Gestión, no se eligen
        area(s, "DIRECCION", "Dirección General", null, "Gestión institucional", TipoArea.CONDUCCION, ++orden);
        area(s, "SUBGERENCIA", "Subgerencia", null, "Supervisa el funcionamiento diario y las jefaturas de sección", TipoArea.CONDUCCION, ++orden);
        area(s, "CALIDAD", "Gestión de calidad y comunicación", null, "Novedades, protocolos y comunicación interna", TipoArea.CONDUCCION, ++orden);
        area(s, "DICAD", "DICAD", null, "Departamento de Investigación, Capacitación y Docencia", TipoArea.CONDUCCION, ++orden);
        // Apoyo
        area(s, "ADMINISTRACION", "Administración y recepción", null, "Recepción, turnos y cambios de horario", TipoArea.APOYO, ++orden);
        area(s, "TECNICO", "Personal técnico", null, "Apoyo técnico", TipoArea.APOYO, ++orden);
        area(s, "MANTENIMIENTO", "Mantenimiento y maestranza", null, "Limpieza y mantenimiento del edificio", TipoArea.APOYO, ++orden);

        Sector neuro = s.get("NEURO_ADULTOS");
        Sector trauma = s.get("TRAUMATOLOGIA");
        Sector adm = s.get("ADMINISTRACION");
        Sector mae = s.get("MANTENIMIENTO");

        // --- Usuarios: personas ficticias (usuario = DNI o alias de demo). Nunca nombres reales del Centro. ---
        Usuario direccion = usuario("direccion", hash, "Laura", "Méndez", "Directora", Rol.DIRECCION, s.get("DIRECCION"), "101", ahora);
        Usuario comunicacion = usuario("comunicacion", hash, "Pablo", "Ríos", "Encargado de calidad y comunicación", Rol.COMUNICACION, s.get("CALIDAD"), "102", ahora);
        Usuario refNeuro = usuario("referente.neuro", hash, "Marta", "Gómez", "Coordinadora de Neurorehabilitación Adultos", Rol.REFERENTE, neuro, "201", ahora);
        Usuario terapista = usuario("terapista", hash, "Diego", "Sosa", "Terapista ocupacional", Rol.PROFESIONAL, neuro, "202", ahora);
        Usuario kinesio = usuario("kinesio", hash, "Ana", "Torres", "Kinesióloga", Rol.PROFESIONAL, trauma, "301", ahora);
        Usuario refTrauma = usuario("referente.trauma", hash, "Sergio", "Paz", "Referente de Traumatología", Rol.REFERENTE, trauma, "300", ahora);
        Usuario admin = usuario("administracion", hash, "Carla", "Núñez", "Administrativa", Rol.ADMINISTRATIVO, adm, "401", ahora);
        Usuario refMae = usuario("referente.mae", hash, "Jorge", "Díaz", "Encargado de mantenimiento", Rol.REFERENTE, mae, "501", ahora);
        Usuario maestranza = usuario("maestranza", hash, "Rosa", "Benítez", "Auxiliar de limpieza", Rol.MAESTRANZA, mae, null, ahora);
        // Alta nueva: en su primer ingreso confirma su área o elige otra.
        Usuario ingresante = usuario("ingresante", hash, "Julia", "Ferrero", "Fonoaudióloga", Rol.PROFESIONAL, s.get("NEURO_PEDIATRICA"), null, ahora);
        ingresante.setAreaConfirmada(false);
        // DICAD (docencia): conducción, la asigna Gestión. Publica capacitaciones por facultad, no por rol.
        Usuario docencia = usuario("docencia", hash, "Lucía", "Herrera", "Coordinadora de docencia", Rol.PROFESIONAL, s.get("DICAD"), "601", ahora);
        refMae.setTelefono("11 5555-0501");
        refNeuro.setTelefono("11 5555-0201");

        s.get("DIRECCION").setReferente(direccion);
        s.get("CALIDAD").setReferente(comunicacion);
        neuro.setReferente(refNeuro);
        trauma.setReferente(refTrauma);
        adm.setReferente(admin);
        mae.setReferente(refMae);

        // --- Facultades de publicación (las asigna Gestión; acá, Dirección): quién publica qué ---
        facultad(admin, FacultadPublicacion.PUBLICA_CAMBIOS_HORARIO, direccion, ahora);
        facultad(comunicacion, FacultadPublicacion.PUBLICA_NOVEDADES_Y_PROTOCOLOS, direccion, ahora);
        facultad(docencia, FacultadPublicacion.PUBLICA_CAPACITACIONES, direccion, ahora);

        // --- Avisos ---
        Aviso bienvenida = new Aviso("Nueva forma de comunicarnos",
                "Desde hoy lo oficial va por Centro Conectado y no por WhatsApp personal. "
                        + "Por favor, marcá este aviso como leído.",
                TipoAviso.NOVEDAD, true, true, comunicacion, ahora.minusDays(1), ahora.plusDays(30));
        avisoRepository.save(bienvenida);

        Aviso horario = new Aviso("Cambio de horario en Neurorehabilitación Adultos",
                "Desde el lunes el primer turno de la mañana empieza a las 7:30 en lugar de las 8:00.",
                TipoAviso.CAMBIO_HORARIO, false, true, refNeuro, ahora.minusHours(5), ahora.plusDays(10));
        horario.reemplazarSectores(Set.of(neuro));
        horario.setRigeDesde(hoy.with(TemporalAdjusters.next(DayOfWeek.MONDAY)));
        avisoRepository.save(horario);

        // Cambio de horario para todo el Centro (lo publica Administración, con su facultad): rige mañana.
        Aviso horarioRecepcion = new Aviso("Recepción abre a las 7:00",
                "Desde mañana la recepción abre a las 7:00 en lugar de las 7:30. El cierre sigue a las 20:00.",
                TipoAviso.CAMBIO_HORARIO, false, false, admin, ahora.minusHours(3), ahora.plusDays(7));
        horarioRecepcion.setRigeDesde(hoy.plusDays(1));
        avisoRepository.save(horarioRecepcion);

        Aviso urgenteMae = new Aviso("Corte de agua 14 a 16 h",
                "Mantenimiento de tanque. Reprogramar limpieza de baños del primer piso para después de las 16 h.",
                TipoAviso.URGENTE, true, false, refMae, ahora.minusHours(2), ahora.plusDays(1));
        urgenteMae.reemplazarSectores(Set.of(mae));
        avisoRepository.save(urgenteMae);

        avisoRepository.save(new Aviso("Campaña de vacunación antigripal",
                "Del 18 al 22 en el consultorio 3, de 9 a 12 h. Traer DNI.",
                TipoAviso.NOVEDAD, false, false, direccion, ahora.minusDays(2), ahora.plusDays(14)));
        avisoRepository.save(new Aviso("Nuevo menú del comedor",
                "Se suma opción vegetariana todos los días.",
                TipoAviso.NOVEDAD, false, false, comunicacion, ahora.minusDays(3), ahora.plusDays(2)));

        // --- Agenda ---
        Evento reunion = new Evento("Reunión de equipo de Neurorehabilitación Adultos", "Novedades del servicio y protocolos.",
                TipoEvento.REUNION, "Sala de reuniones", hoy.atTime(14, 0), hoy.atTime(15, 0), 30, refNeuro, ahora);
        reunion.reemplazarSectores(Set.of(neuro));
        eventoRepository.save(reunion);
        eventoRepository.save(new Evento("Capacitación: lavado de manos", "Obligatoria para todo el personal.",
                TipoEvento.CAPACITACION, "SUM", hoy.atTime(10, 0), hoy.atTime(11, 0), 60, comunicacion, ahora));
        eventoRepository.save(new Evento("Desayuno de bienvenida", "Recibimos a las personas que ingresaron este mes.",
                TipoEvento.EVENTO, "Sala de descanso", hoy.plusDays(2).atTime(9, 0), hoy.plusDays(2).atTime(10, 0),
                1440, direccion, ahora));
        Evento ateneo = new Evento("Ateneo: novedades en rehabilitación de la marcha",
                "Presentación del equipo y discusión abierta. Sin datos de pacientes.", TipoEvento.ATENEO,
                "SUM", hoy.plusDays(3).atTime(13, 0), hoy.plusDays(3).atTime(14, 0), 60, refNeuro, ahora);
        ateneo.reemplazarSectores(Set.of(neuro));
        eventoRepository.save(ateneo);
        // Reunión semanal del equipo de gestión: los miércoles, solo para referentes y Dirección. La Agenda no
        // tiene recurrencia: el seed carga las próximas semanas.
        LocalDate miercoles = hoy.with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY));
        for (int semana = 0; semana < SEMANAS_REUNION_GESTION; semana++) {
            LocalDate dia = miercoles.plusWeeks(semana);
            Evento gestion = new Evento("Reunión del equipo de gestión",
                    "Jefaturas de sección y Dirección: pedidos entre áreas, novedades y agenda de la semana.",
                    TipoEvento.REUNION, "Sala de reuniones", dia.atTime(8, 30), dia.atTime(9, 30), 30, direccion, ahora);
            gestion.setSoloReferentes(true);
            eventoRepository.save(gestion);
        }

        // --- Mi puesto ---
        // Maestranza, con íconos grandes (vista simple).
        tareaRepository.save(new TareaPuesto(mae, null, "Limpiar baños planta baja", "Con producto azul. Reponer papel.", "banio", Frecuencia.DIARIA, 1));
        tareaRepository.save(new TareaPuesto(mae, null, "Vaciar cestos", "Bolsa negra: común. Bolsa roja: patogénicos.", "basura", Frecuencia.DIARIA, 2));
        tareaRepository.save(new TareaPuesto(mae, null, "Trapear pasillos", "Poner cartel de piso mojado.", "trapeador", Frecuencia.DIARIA, 3));
        tareaRepository.save(new TareaPuesto(mae, null, "Limpiar sala de espera", "Sillas, mesas y picaportes.", "silla", Frecuencia.DIARIA, 4));
        tareaRepository.save(new TareaPuesto(mae, null, "Reponer jabón y alcohol", "Todos los dispensers.", "jabon", Frecuencia.DIARIA, 5));
        tareaRepository.save(new TareaPuesto(mae, null, "Revisar las salas antes de abrir", MUESTRA, "llave", Frecuencia.DIARIA, 6));
        tareaRepository.save(new TareaPuesto(mae, null, "Registrar los pedidos de arreglo del día", MUESTRA, "documento", Frecuencia.DIARIA, 7));
        tareaRepository.save(new TareaPuesto(mae, null, "Limpiar vidrios", "Ventanas de planta baja.", "ventana", Frecuencia.SEMANAL, 1));
        tareaRepository.save(new TareaPuesto(mae, null, "Revisar stock de limpieza", "Avisar a tu referente lo que falta.", "caja", Frecuencia.SEMANAL, 2));
        // Resto de las áreas: ejemplos ficticios de la demo, sin pacientes. Las tareas reales las dan los jefes de
        // cada área. Personal técnico queda sin tareas hasta saber qué hace el área.
        tareas(s.get("NEURO_ADULTOS"), "Preparar el consultorio y los equipos del turno", "Registrar la asistencia del día en el sistema de turnos",
                "Revisar el vestuario y la sala de hidroterapia antes del primer turno");
        tareas(s.get("NEURO_PEDIATRICA"), "Ordenar el material de juego de la sala", "Registrar la asistencia del día", "Avisar a Mantenimiento si falta algo");
        tareas(s.get("NEUROCIENCIAS"), "Preparar los materiales de evaluación del día", "Registrar la asistencia del día");
        semanal(s.get("NEUROCIENCIAS"), "Revisar la agenda de evaluaciones de la semana");
        tareas(s.get("TEA_DESARROLLO"), "Preparar la sala y los materiales del turno", "Registrar la asistencia del día");
        semanal(s.get("TEA_DESARROLLO"), "Revisar la agenda de la semana");
        tareas(s.get("INCLUSION_ESCOLAR"), "Confirmar la agenda de visitas a escuelas del día", "Registrar lo hecho en la planilla administrativa");
        tareas(s.get("EVAL_DESARROLLO"), "Preparar los materiales de evaluación del día");
        semanal(s.get("EVAL_DESARROLLO"), "Revisar la agenda de evaluaciones de la semana");
        tareas(s.get("CENTRO_DE_DIA"), "Ordenar la sala de cada grupo", "Registrar la asistencia del día");
        tareas(s.get("CET"), "Ordenar el aula y los materiales", "Registrar la asistencia del día");
        tareas(s.get("CARDIOLOGIA"), "Preparar el consultorio y los equipos de estudios del día", "Registrar la asistencia del día");
        tareas(s.get("TRAUMATOLOGIA"), "Preparar el consultorio y la sala", "Registrar la asistencia del día");
        tareas(s.get("SUELO_PELVICO"), "Preparar el consultorio", "Registrar la asistencia del día");
        tareas(s.get("OTROS_CONSULTORIOS"), "Preparar el consultorio", "Registrar la asistencia del día");
        tareas(s.get("LAB_BIOMECANICO"), "Revisar y dejar listos los equipos de estudios del día",
                "Registrar los estudios hechos en la planilla administrativa");
        tareas(s.get("DIRECCION"), "Revisar los pedidos vencidos del tablero", "Revisar el buzón");
        tareas(s.get("SUBGERENCIA"), "Revisar los pedidos pendientes entre áreas");
        semanal(s.get("SUBGERENCIA"), "Revisar la agenda de la semana");
        tareas(s.get("CALIDAD"), "Revisar los avisos por vencer", "Revisar documentos de Biblioteca por vencer");
        tareas(s.get("DICAD"), "Actualizar el material de docencia");
        semanal(s.get("DICAD"), "Revisar la agenda de capacitaciones de la semana");
        tareas(adm, "Revisar los cambios de horario del día", "Revisar los turnos de la jornada");

        // --- Pedidos entre áreas (sin datos de pacientes: consultorio, día y horario del turno y «ver HC») ---
        Pedido p1 = pedido(TipoPedido.INTERCONSULTA, "Interconsulta: turno del martes 10 h, consultorio 4",
                "Pedido de evaluación por Traumatología. Los datos están en la HC.",
                Prioridad.ALTA, neuro, trauma, terapista, ahora.minusHours(30));
        Pedido p2 = pedido(TipoPedido.PEDIDO, "Reposición de guantes talle M",
                "Quedan dos cajas en el gimnasio de Neurorehabilitación.", Prioridad.MEDIA, neuro, adm, refNeuro,
                ahora.minusHours(10));
        Pedido p3 = pedido(TipoPedido.PEDIDO, "Limpieza de consultorio 2",
                "Se derramó gel de ultrasonido.", Prioridad.ALTA, trauma, mae, kinesio, ahora.minusHours(1));
        p2.cambiarEstado(EstadoPedido.EN_CURSO, ahora.minusHours(4));
        p2.setAsignadoA(admin);
        movimientoRepository.save(new PedidoMovimiento(p2, admin, EstadoPedido.PENDIENTE, EstadoPedido.EN_CURSO,
                "Pedido hecho al proveedor", ahora.minusHours(4)));
        log.debug("Pedidos demo: {}, {}, {}", p1.getCodigo(), p2.getCodigo(), p3.getCodigo());

        // --- Buzón ---
        buzonRepository.save(new MensajeBuzon("DEMO7K3P9Q", TipoMensaje.SUGERENCIA, "Más sillas en la sala de descanso",
                "En el horario de almuerzo no alcanzan.", false, maestranza, mae, ahora.plusHours(48), ahora.minusHours(24)));
        buzonRepository.save(new MensajeBuzon("DEMO4M8W2T", TipoMensaje.RECLAMO, "Demora en respuestas de otras áreas",
                "Las interconsultas tardan más de 3 días.", true, null, null, ahora.minusHours(2), ahora.minusHours(74)));

        // --- Biblioteca ---
        // Documentos ficticios, sin datos de pacientes. Si hay un seed/biblioteca/<slug>.txt, ese es su texto
        // para el asistente. Los de un solo sector, el vencido y el inactivo llevan un código único ("canario")
        // que los tests usan para detectar fugas: nunca puede aparecer para quien no debe verlo.
        // Títulos y textos congelados junto con el asistente (son el corpus de sus evals y de los embeddings
        // precalculados): solo cambió el área de cada uno. Se reescriben cuando se retome el asistente.
        doc("Manual de inducción", "Todo lo que necesitás saber en tu primera semana.", CategoriaDocumento.MANUAL_INDUCCION, null, comunicacion, ahora, 120);
        doc("Reglamento interno básico", "Horarios, licencias y uso de espacios.", CategoriaDocumento.REGLAMENTO, null, direccion, ahora, 120, "3.2");
        doc("Misión, visión y valores", null, CategoriaDocumento.INSTITUCIONAL, null, direccion, ahora, 120);
        // Nuevo, fuera del corpus del asistente: el texto va en la descripción y no se indexa (sin embeddings nuevos).
        doc("Valores del Centro", textoInstitucional("valores-del-centro"), CategoriaDocumento.INSTITUCIONAL, null,
                direccion, ahora, 365);
        doc("Kit de bienvenida", "Plano, contactos y primeros pasos.", CategoriaDocumento.KIT_BIENVENIDA, null, comunicacion, ahora, 120);
        doc("Protocolo de higiene de manos", "Los 5 momentos.", CategoriaDocumento.PROTOCOLO, null, comunicacion, ahora, 2, "2.0"); // vence pronto: demo de "por vencer"
        doc("Plan de evacuación ante incendio", "Alarma, roles y punto de encuentro.", CategoriaDocumento.PROTOCOLO, null, direccion, ahora, 120, "1.4");
        doc("Protocolo de residuos patogénicos", "Bolsa roja, manipulación y traslado.", CategoriaDocumento.PROTOCOLO, mae, refMae, ahora, 120, "4.0");
        doc("Protocolo de pase de guardia", "Estructura SBAR.", CategoriaDocumento.PROTOCOLO, neuro, refNeuro, ahora, 120, "2.0");
        doc("Protocolo de cobertura de ausencias en turno noche", "Qué hacer si falta personal de 22 a 6 h.", CategoriaDocumento.PROTOCOLO, neuro, refNeuro, ahora, 120, "1.1");
        doc("Préstamo de equipos de rehabilitación", "Armario, registro y devolución.", CategoriaDocumento.PROTOCOLO, trauma, refTrauma, ahora, 120);
        doc("Circuito de admisión y turnos", "Recepción, sobreturnos y cierre de caja.", CategoriaDocumento.MANUAL_INDUCCION, adm, admin, ahora, 120, "1.3");
        // Vencido hace 15 días: nadie, ni Dirección, debe recibir respuestas basadas en él.
        Documento vencido = doc("Guardia de fin de semana 2025", "Esquema anterior.", CategoriaDocumento.PROTOCOLO, neuro, refNeuro, ahora, -15, "2025");
        vencido.setPublicadoEn(ahora.minusDays(200));
        // Dado de baja: tampoco.
        doc("Manual del sistema de turnos anterior", "Reemplazado por el sistema actual.", CategoriaDocumento.MANUAL_INDUCCION, null, comunicacion, ahora, 120)
                .setActivo(false);

        // --- A quién acudir: la tabla del PDF de indicaciones (6 filas) ---
        aQuienAcudirRepository.save(new AQuienAcudir("Cambio de horario o de turno", null, adm, admin, 1));
        aQuienAcudirRepository.save(new AQuienAcudir("Duda sobre un protocolo", null, s.get("CALIDAD"), comunicacion, 2));
        aQuienAcudirRepository.save(new AQuienAcudir("Capacitación o docencia", null, s.get("DICAD"), docencia, 3));
        aQuienAcudirRepository.save(new AQuienAcudir("Una sala o un equipo que no funciona", "Hacé un pedido a Mantenimiento", mae, refMae, 4));
        aQuienAcudirRepository.save(AQuienAcudir.alAreaPropia("Una inquietud sobre el trabajo",
                "Hablalo con tu jefe o jefa, o con el referente de tu área", "Tu jefe o referente de área", 5));
        aQuienAcudirRepository.save(AQuienAcudir.aPantalla("Una queja o sugerencia",
                "Escribí en el Buzón de la app, con opción anónima", "Buzón", "/buzon", 6));

        completarCodigosDeAcceso();
        log.info("Seed de demo cargado. Usuarios: direccion, comunicacion, referente.neuro, terapista, kinesio, "
                + "referente.trauma, administracion, referente.mae, maestranza, ingresante, docencia · contraseña: {}", PASSWORD_DEMO);
    }

    /**
     * Guarda en cada área el hash del código de acceso de la demo. Si el código cambió, lo actualiza; si quedó
     * vacío, lo borra (ningún área se puede desbloquear). Las áreas comparten el hash: se calcula una sola vez.
     */
    private void completarCodigosDeAcceso() {
        String codigo = demo.codigoAccesoArea();
        Set<String> vigentes = new HashSet<>();
        String nuevo = null;
        for (Sector sector : sectorRepository.findAll()) {
            String actual = sector.getCodigoAccesoHash();
            if (!demo.hayCodigoAccesoArea()) {
                sector.setCodigoAccesoHash(null);
                continue;
            }
            if (actual != null && (vigentes.contains(actual) || passwordEncoder.matches(codigo, actual))) {
                vigentes.add(actual);
                continue;
            }
            if (nuevo == null) {
                nuevo = passwordEncoder.encode(codigo);
            }
            sector.setCodigoAccesoHash(nuevo);
        }
    }

    private void area(Map<String, Sector> areas, String codigo, String nombre, String grupo, String descripcion,
                      TipoArea tipo, int orden) {
        areas.put(codigo, sectorRepository.save(new Sector(codigo, nombre, descripcion, tipo, grupo, orden,
                tipo != TipoArea.CONDUCCION)));
    }

    private void tareas(Sector sector, String... titulos) {
        for (int i = 0; i < titulos.length; i++) {
            tareaRepository.save(new TareaPuesto(sector, null, titulos[i], MUESTRA, icono(titulos[i]), Frecuencia.DIARIA, i + 1));
        }
    }

    private void semanal(Sector sector, String titulo) {
        tareaRepository.save(new TareaPuesto(sector, null, titulo, MUESTRA, icono(titulo), Frecuencia.SEMANAL, 1));
    }

    private static String icono(String titulo) {
        String t = titulo.toLowerCase(Locale.ROOT);
        if (t.contains("registrar")) return "documento";
        if (t.contains("agenda")) return "calendario";
        if (t.contains("pedidos")) return "flechas";
        if (t.contains("buzón")) return "buzon";
        if (t.contains("revisar")) return "lupa";
        return "check";
    }

    private Usuario usuario(String usuario, String hash, String nombre, String apellido, String puesto, Rol rol,
                            Sector sector, String interno, LocalDateTime ahora) {
        Usuario u = new Usuario(usuario, hash, nombre, apellido, puesto, rol, sector, ahora);
        u.setInterno(interno);
        u.setEmail(rol == Rol.MAESTRANZA ? null : usuario.replace('.', '_') + "@centro.demo");
        u.setDebeCambiarPassword(false);
        u.setAreaConfirmada(true);
        return usuarioRepository.save(u);
    }

    private void facultad(Usuario u, FacultadPublicacion f, Usuario asignadaPor, LocalDateTime ahora) {
        facultadRepository.save(new UsuarioFacultad(u.getId(), f, asignadaPor, ahora));
        facultadAuditoriaRepository.save(new FacultadAuditoria(u, f, AccionFacultad.ASIGNADA, asignadaPor, ahora));
    }

    private Pedido pedido(TipoPedido tipo, String asunto, String detalle, Prioridad prioridad, Sector origen,
                          Sector destino, Usuario creador, LocalDateTime creadoEn) {
        Pedido p = new Pedido(tipo, asunto, detalle, prioridad, origen, destino, creador, null,
                creadoEn.plusHours(prioridad.getHorasPlazo()), creadoEn);
        pedidoRepository.save(p);
        p.setCodigo(String.format("%s-%06d", tipo == TipoPedido.INTERCONSULTA ? "INT" : "PED", p.getId()));
        movimientoRepository.save(new PedidoMovimiento(p, creador, null, EstadoPedido.PENDIENTE, "Pedido creado", creadoEn));
        return p;
    }

    private Documento doc(String titulo, String descripcion, CategoriaDocumento categoria, Sector sector, Usuario autor,
                          LocalDateTime ahora, int diasVigencia) {
        return doc(titulo, descripcion, categoria, sector, autor, ahora, diasVigencia, "1.0");
    }

    private Documento doc(String titulo, String descripcion, CategoriaDocumento categoria, Sector sector, Usuario autor,
                          LocalDateTime ahora, int diasVigencia, String version) {
        String slug = Normalizer.normalize(titulo, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-");
        Documento d = new Documento(titulo, descripcion, categoria, "/docs/" + slug + ".pdf", sector,
                version, autor, ahora.minusDays(10), ahora.plusDays(diasVigencia));
        // Queda PENDIENTE: lo indexa el asistente al arrancar (si está habilitado).
        textoDeDemo(slug).ifPresent(texto -> {
            d.setContenido(texto);
            d.setIndexacion(EstadoIndexacion.PENDIENTE, null);
        });
        return documentoRepository.save(d);
    }

    /** Texto corto de un archivo de seed/institucional (va en la descripción del documento, no se indexa). */
    private static String textoInstitucional(String nombre) {
        ClassPathResource recurso = new ClassPathResource("seed/institucional/" + nombre + ".txt");
        try {
            return recurso.getContentAsString(StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el texto institucional " + nombre, e);
        }
    }

    private static Optional<String> textoDeDemo(String slug) {
        ClassPathResource recurso = new ClassPathResource("seed/biblioteca/" + slug + ".txt");
        if (!recurso.exists()) {
            return Optional.empty();
        }
        try {
            return Optional.of(recurso.getContentAsString(StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el texto de demo " + slug, e);
        }
    }
}
