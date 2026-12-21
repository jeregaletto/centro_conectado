/**
 * Tipos de la API de Centro Conectado.
 * Generados a mano a partir de los records de backend/src/main/java/com/centroconectado/api/**\/dto
 * y de los enums de cada módulo. Si cambia un DTO en el backend, cambiá acá.
 *
 * Convenciones de fechas del backend (Jackson, zona America/Argentina/Buenos_Aires):
 * - `FechaHora` (LocalDateTime): "2026-11-12T14:00:00" o con fracción "2026-11-12T18:52:20.7037187", SIN zona.
 * - `Fecha` (LocalDate): "2026-11-12".
 * - `Instante` (Instant): "2026-11-13T09:00:00Z", con zona UTC.
 */

export type FechaHora = string;
export type Fecha = string;
export type Instante = string;

// ---------- usuarios ----------

export type Rol = "DIRECCION" | "COMUNICACION" | "REFERENTE" | "PROFESIONAL" | "ADMINISTRATIVO" | "MAESTRANZA";
export type Vista = "COMPLETA" | "SIMPLE";
export type Permiso =
  | "PUBLICAR_GENERAL"
  | "PUBLICAR_SECTOR"
  | "MODERAR_AVISOS"
  | "VER_LECTURAS"
  | "GESTIONAR_TAREAS_GENERAL"
  | "GESTIONAR_TAREAS_SECTOR"
  | "GESTIONAR_BUZON"
  | "GESTIONAR_BIBLIOTECA"
  | "GESTIONAR_USUARIOS"
  | "VER_TODOS_LOS_PEDIDOS";

/** FacultadPublicacion: se asigna a personas (Gestión → Usuarios), no a roles. */
export type FacultadPublicacion =
  | "PUBLICA_CAMBIOS_HORARIO"
  | "PUBLICA_NOVEDADES_Y_PROTOCOLOS"
  | "PUBLICA_CAPACITACIONES"
  | "PUBLICA_URGENTES";

/** TipoPublicacion: los tipos de aviso y de evento juntos (los nombres coinciden con TipoAviso y TipoEvento). */
export type TipoPublicacion =
  | "NOVEDAD"
  | "CAMBIO_HORARIO"
  | "URGENTE"
  | "EVENTO"
  | "CAPACITACION"
  | "REUNION"
  | "ATENEO";

/** AlcancePublicacion: CENTRO = todo el Centro o las áreas que elija; AREA = solo su área. */
export type AlcancePublicacion = "CENTRO" | "AREA";

/** PublicacionPermitidaDto */
export interface PublicacionPermitida {
  tipo: TipoPublicacion;
  etiqueta: string;
  alcance: AlcancePublicacion;
}

/** SectorResumenDto */
export interface SectorResumen {
  id: number;
  codigo: string;
  nombre: string;
}

/** UsuarioActualDto: lo que viene en el login y en GET /api/auth/me */
export interface UsuarioActual {
  id: number;
  usuario: string;
  nombre: string;
  apellido: string;
  puesto: string;
  rol: Rol;
  rolEtiqueta: string;
  vista: Vista;
  sector: SectorResumen;
  permisos: Permiso[];
  /** Leídas de la base en cada GET /auth/me: un cambio de Gestión rige en la próxima pantalla. */
  facultades: FacultadPublicacion[];
  /** Qué tipos puede publicar y hasta dónde (rol + facultades). Vacío: no publica nada. */
  publicacion: PublicacionPermitida[];
  debeCambiarPassword: boolean;
  /** false: en este ingreso tiene que confirmar su área o elegir otra (altas nuevas). */
  areaConfirmada: boolean;
}

/** ElegirAreaRequest (PUT /api/auth/area, vía /api/session/area) */
export interface ElegirAreaRequest {
  sectorId: number;
  /** Código de acceso del área nueva: lo exige el backend para cambiar de área (no para la primera elección). */
  codigo?: string;
}

/** LoginResponse */
export interface LoginResponse {
  token: string;
  expiraEn: Instante;
  usuario: UsuarioActual;
}

/** LoginRequest */
export interface LoginRequest {
  usuario: string;
  password: string;
}

/** CambiarPasswordRequest */
export interface CambiarPasswordRequest {
  actual: string;
  nueva: string;
}

/** ContactoDto */
export interface Contacto {
  id: number;
  nombre: string;
  puesto: string | null;
  sector: string | null;
  telefono: string | null;
  interno: string | null;
  email: string | null;
}

/** TipoArea: cómo agrupa el PDF de indicaciones las 20 áreas del Centro. */
export type TipoArea = "ASISTENCIAL" | "CONDUCCION" | "APOYO";

/** SectorDto: un área del Centro. */
/** Área ajena desbloqueada con el código de acceso (solo lectura). El token queda en una cookie HttpOnly. */
export interface AreaDesbloqueada {
  sectorId: number;
  sectorNombre: string;
  expiraEn: string;
}

export interface Sector {
  id: number;
  codigo: string;
  nombre: string;
  descripcion: string | null;
  tipo: TipoArea;
  /** Servicio que agrupa sub-áreas («Reh. física y consultorios»); null si no tiene. */
  grupo: string | null;
  /** Si la persona la puede elegir como su área (conducción y docencia: no, las asigna Gestión). */
  seleccionable: boolean;
  referente: Contacto | null;
  integrantes: number;
}

/** AQuienAcudirDto */
export interface AQuienAcudir {
  id: number;
  tema: string;
  descripcion: string | null;
  /** Null si el destino es una pantalla de la app (el Buzón). */
  sector: SectorResumen | null;
  contacto: Contacto | null;
  /** Texto del destino cuando no es solo un área ("Buzón", "Tu jefe o referente de área"). */
  destino: string | null;
  /** Ruta de la app para ir directo ("/buzon"). */
  enlace: string | null;
  /** La fila apunta al área de quien consulta (la resuelve el backend). */
  areaPropia: boolean;
}

/** UsuarioAdminDto */
export interface UsuarioAdmin {
  id: number;
  usuario: string;
  nombre: string;
  apellido: string;
  email: string | null;
  telefono: string | null;
  interno: string | null;
  puesto: string;
  rol: Rol;
  sector: SectorResumen;
  activo: boolean;
  debeCambiarPassword: boolean;
  creadoEn: FechaHora;
  facultades: FacultadPublicacion[];
}

/** AsignarFacultadesRequest (PUT /api/admin/usuarios/{id}/facultades): las que la persona tiene que quedar teniendo. */
export interface AsignarFacultadesRequest {
  facultades: FacultadPublicacion[];
}

/** FacultadAuditoriaDto */
export interface FacultadAuditoria {
  id: number;
  facultad: FacultadPublicacion;
  accion: "ASIGNADA" | "QUITADA";
  actorId: number;
  actor: string;
  fecha: FechaHora;
}

/** CrearUsuarioRequest */
export interface CrearUsuarioRequest {
  usuario: string;
  nombre: string;
  apellido: string;
  email: string | null;
  telefono: string | null;
  interno: string | null;
  puesto: string;
  rol: Rol;
  sectorId: number;
  passwordInicial: string;
}

/** ActualizarUsuarioRequest */
export interface ActualizarUsuarioRequest {
  nombre: string;
  apellido: string;
  email: string | null;
  telefono: string | null;
  interno: string | null;
  puesto: string;
  rol: Rol;
  sectorId: number;
  activo: boolean;
}

// ---------- avisos ----------

export type TipoAviso = "NOVEDAD" | "CAMBIO_HORARIO" | "URGENTE";

/** AvisoDto */
export interface Aviso {
  id: number;
  titulo: string;
  cuerpo: string;
  tipo: TipoAviso;
  fijado: boolean;
  requiereLectura: boolean;
  leido: boolean;
  /** Id de quien publicó. */
  autorId: number;
  autor: string;
  publicadoEn: FechaHora;
  vigenteHasta: FechaHora;
  porVencer: boolean;
  /** Desde qué día rige (solo cambios de horario). */
  rigeDesde: Fecha | null;
  /** Vacío = todo el Centro. */
  sectores: string[];
}

/** GuardarAvisoRequest */
export interface GuardarAvisoRequest {
  titulo: string;
  cuerpo: string;
  tipo: TipoAviso;
  fijado: boolean;
  requiereLectura: boolean;
  vigenteHasta: FechaHora | null;
  /** Obligatorio solo para CAMBIO_HORARIO; en los otros tipos el backend lo ignora. */
  rigeDesde: Fecha | null;
  /** Vacío = todo el Centro (solo Dirección/Comunicación). */
  sectorIds: number[];
}

/** LecturasDto */
export interface Lecturas {
  avisoId: number;
  destinatarios: number;
  leyeron: number;
  porcentaje: number;
  pendientes: Contacto[];
}

// ---------- agenda ----------

export type TipoEvento = "EVENTO" | "CAPACITACION" | "REUNION" | "ATENEO";

/** Filtro de la Agenda (lo aplica el backend): SECTOR = Mi sector, CENTRO = Todo el Centro. */
export type AlcanceAgenda = "SECTOR" | "CENTRO";

/** De dónde sale una entrada de la Agenda. */
export type OrigenAgenda = "EVENTO" | "CAMBIO_HORARIO";

/** EventoDto: un evento, o un cambio de horario derivado de su aviso el día que rige. */
export interface Evento {
  /** Null en los cambios de horario (no son eventos guardados). */
  id: number | null;
  titulo: string;
  descripcion: string | null;
  /** Null en los cambios de horario. */
  tipo: TipoEvento | null;
  lugar: string | null;
  inicio: FechaHora;
  fin: FechaHora;
  recordatorioMinutos: number | null;
  autor: string;
  sectores: string[];
  origen: OrigenAgenda;
  /** El aviso del que sale (solo cambios de horario). */
  avisoId: number | null;
  /** A dónde lleva en la app (solo cambios de horario: al aviso). */
  enlace: string | null;
  soloLectura: boolean;
  todoElDia: boolean;
  /** Solo para el equipo de gestión (referentes y Dirección). */
  soloReferentes: boolean;
}

/** GuardarEventoRequest */
export interface GuardarEventoRequest {
  titulo: string;
  descripcion: string | null;
  tipo: TipoEvento;
  lugar: string | null;
  inicio: FechaHora;
  fin: FechaHora;
  recordatorioMinutos: number | null;
  sectorIds: number[];
}

// ---------- notificaciones ----------

export type TipoNotificacion =
  | "AVISO_URGENTE"
  | "CAMBIO_HORARIO"
  | "AVISO_LECTURA_OBLIGATORIA"
  | "RECORDATORIO_EVENTO"
  | "PEDIDO_NUEVO"
  | "PEDIDO_ACTUALIZADO"
  | "BUZON_NUEVO"
  | "BUZON_RESPONDIDO"
  | "CONTENIDO_POR_VENCER"
  | "RESUMEN_SEMANAL"
  | "CAMBIO_AREA";

/** NotificacionDto. `link` es una ruta del frontend ("/pedidos/3"). */
export interface Notificacion {
  id: number;
  tipo: TipoNotificacion;
  titulo: string;
  mensaje: string | null;
  link: string | null;
  leida: boolean;
  creadaEn: FechaHora;
}

/** ContadorDto */
export interface Contador {
  noLeidas: number;
}

// ---------- mi puesto ----------

export type Frecuencia = "DIARIA" | "SEMANAL";

/** AvanceDto */
export interface Avance {
  hechas: number;
  total: number;
  porcentaje: number;
}

/** TareaDelDiaDto */
export interface TareaDelDia {
  id: number;
  titulo: string;
  descripcion: string | null;
  icono: string;
  frecuencia: Frecuencia;
  completada: boolean;
  completadaEn: FechaHora | null;
}

/** ProtocoloDto */
export interface Protocolo {
  id: number;
  titulo: string;
  url: string;
  /** true: PDF propio (se abre con rutaPdf). false: url es un enlace externo. */
  tienePdf: boolean;
}

/** MiPuestoDto */
export interface MiPuesto {
  fecha: Fecha;
  puesto: string | null;
  sector: string | null;
  tareas: TareaDelDia[];
  avance: Avance;
  referente: Contacto | null;
  protocolos: Protocolo[];
}

/** TareaPuestoDto */
export interface TareaPuesto {
  id: number;
  sector: SectorResumen;
  puesto: string | null;
  titulo: string;
  descripcion: string | null;
  icono: string;
  frecuencia: Frecuencia;
  orden: number;
  activa: boolean;
}

/** GuardarTareaRequest */
export interface GuardarTareaRequest {
  sectorId: number;
  puesto: string | null;
  titulo: string;
  descripcion: string | null;
  icono: string;
  frecuencia: Frecuencia;
  orden: number;
}

/** AvanceUsuarioDto */
export interface AvanceUsuario {
  usuario: Contacto;
  avance: Avance;
}

// ---------- pedidos ----------

export type TipoPedido = "PEDIDO" | "INTERCONSULTA";
export type Prioridad = "ALTA" | "MEDIA" | "BAJA";
export type EstadoPedido = "PENDIENTE" | "EN_CURSO" | "RESUELTO" | "RECHAZADO" | "CANCELADO";

/** PedidoDto */
export interface Pedido {
  id: number;
  codigo: string;
  tipo: TipoPedido;
  asunto: string;
  detalle: string;
  prioridad: Prioridad;
  estado: EstadoPedido;
  sectorOrigen: SectorResumen;
  sectorDestino: SectorResumen;
  creadoPor: string;
  asignadoA: string | null;
  plazo: FechaHora;
  vencido: boolean;
  /** Horas que faltan para el plazo (negativo = vencido). Null si está cerrado. */
  horasRestantes: number | null;
  creadoEn: FechaHora;
  actualizadoEn: FechaHora | null;
  cerradoEn: FechaHora | null;
}

/** MovimientoDto */
export interface Movimiento {
  id: number;
  usuario: string;
  estadoAnterior: EstadoPedido | null;
  estadoNuevo: EstadoPedido | null;
  comentario: string | null;
  creadoEn: FechaHora;
}

/** PedidoDetalleDto */
export interface PedidoDetalle {
  pedido: Pedido;
  historial: Movimiento[];
  puedoCambiarEstado: boolean;
  puedoCancelar: boolean;
}

/** CrearPedidoRequest */
export interface CrearPedidoRequest {
  tipo: TipoPedido;
  asunto: string;
  detalle: string;
  sectorDestinoId: number;
  prioridad: Prioridad | null;
  plazo?: FechaHora | null;
  asignadoAId?: number | null;
}

/** CambiarEstadoPedidoRequest */
export interface CambiarEstadoPedidoRequest {
  estado: EstadoPedido;
  comentario: string | null;
}

// ---------- buzón ----------

export type TipoMensaje = "CONSULTA" | "SUGERENCIA" | "RECLAMO";
export type EstadoMensaje = "RECIBIDO" | "EN_REVISION" | "RESPONDIDO" | "CERRADO";

/** MensajeBuzonDto */
export interface MensajeBuzon {
  id: number;
  codigoSeguimiento: string;
  tipo: TipoMensaje;
  asunto: string;
  cuerpo: string;
  anonimo: boolean;
  /** Solo visible para gestores y si no es anónimo. */
  autor: string | null;
  sector: string | null;
  estado: EstadoMensaje;
  creadoEn: FechaHora;
  plazoRespuesta: FechaHora;
  vencido: boolean;
  respuesta: string | null;
  respondidoEn: FechaHora | null;
}

/** EnviarMensajeRequest */
export interface EnviarMensajeRequest {
  tipo: TipoMensaje;
  asunto: string;
  cuerpo: string;
  anonimo: boolean;
}

// ---------- biblioteca ----------

export type CategoriaDocumento = "PROTOCOLO" | "MANUAL_INDUCCION" | "REGLAMENTO" | "INSTITUCIONAL" | "KIT_BIENVENIDA";

/** DocumentoDto */
export interface Documento {
  id: number;
  titulo: string;
  descripcion: string | null;
  categoria: CategoriaDocumento;
  url: string;
  /** true: PDF propio (se abre con rutaPdf, con permisos). false: url es un enlace externo. */
  tienePdf: boolean;
  sector: SectorResumen | null;
  version: string | null;
  publicadoPor: string;
  publicadoEn: FechaHora;
  vigenteHasta: FechaHora;
  porVencer: boolean;
}

/** EstadoAsistenteDto */
export interface EstadoAsistente {
  habilitado: boolean;
}

/** FuenteDto: una fuente citada. Sale de la base, nunca del texto del modelo. */
export interface FuenteAsistente {
  documentoId: number;
  titulo: string;
  version: string | null;
  /** Número de fragmento dentro del documento, desde 1. */
  fragmento: number;
  extracto: string;
  tienePdf: boolean;
}

/** RespuestaAsistenteDto, más `parcial`, que solo manda el agente (POST /preguntar). */
export interface RespuestaAsistente {
  encontrado: boolean;
  respuesta: string;
  fuentes: FuenteAsistente[];
  /** true: una búsqueda chocó con el límite de consultas y puede faltar información. El backend no lo manda. */
  parcial?: boolean;
}

/** GuardarDocumentoRequest */
export interface GuardarDocumentoRequest {
  titulo: string;
  descripcion: string | null;
  categoria: CategoriaDocumento;
  url: string;
  sectorId: number | null;
  version: string | null;
  vigenteHasta: FechaHora | null;
}

// ---------- inicio ----------

/** InicioDto */
export interface Inicio {
  fecha: Fecha;
  saludo: string;
  nombre: string;
  rolEtiqueta: string;
  vista: Vista;
  /** Fijados arriba + los de lectura obligatoria que todavía no leíste. */
  fijados: Aviso[];
  novedades: Aviso[];
  agendaHoy: Evento[];
  notificacionesNoLeidas: number;
  pedidosPendientes: number;
  /** Mensajes del Buzón sin responder; null si no gestionás el Buzón. */
  buzonSinResponder: number | null;
  /** Null si no tenés tareas de puesto. */
  tareasHoy: Avance | null;
}

/** ResumenSemanalDto */
export interface ResumenSemanal {
  desde: Fecha;
  hasta: Fecha;
  avisosNuevos: number;
  avisosDestacados: string[];
  agendaSemana: Evento[];
  pedidosPendientes: number;
  pedidosVencidos: number;
  /** Solo para gestores del buzón; null para el resto. */
  buzonSinResponder: number | null;
}

// ---------- errores ----------

/** ErrorResponse: formato único de error del backend. */
export interface ErrorResponse {
  timestamp: Instante;
  status: number;
  error: string;
  mensaje: string;
  path: string;
  campos: Record<string, string> | null;
}
