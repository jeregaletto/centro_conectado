# Centro Conectado

**Plataforma de comunicación interna para centros de salud.** Una sola web app, que se abre desde el celular sin instalar nada, se vuelve la fuente oficial de información del centro: avisos con confirmación de lectura, agenda, checklist diario por puesto, pedidos entre áreas con plazos, buzón anónimo y directorio. Cada persona ve una versión distinta según su rol.

[![CI](https://github.com/jeregaletto/centro_conectado/actions/workflows/ci.yml/badge.svg)](https://github.com/jeregaletto/centro_conectado/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-007396)
![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F)
![Next.js 16](https://img.shields.io/badge/Next.js-16-000000)
![TypeScript strict](https://img.shields.io/badge/TypeScript-strict-3178C6)
![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-336791)
![Tests](https://img.shields.io/badge/tests-871%20en%20CI%20%2B%2018%20e2e%20a%20mano-A8152E)

> Proyecto de tesis de **Jeremías Galetto**, Técnico Superior en Desarrollo de Software.
> Diseñado para poder implementarse en producción en el **Centro Jerárquicos de Santa Fe (capital), Argentina**.

---

## Índice

- [El problema](#el-problema)
- [La propuesta](#la-propuesta)
- [Qué resuelve, módulo por módulo](#qué-resuelve-módulo-por-módulo)
- [Una app, seis experiencias: roles y vistas](#una-app-seis-experiencias-roles-y-vistas)
- [Capturas](#capturas)
- [Arquitectura](#arquitectura)
- [Estilo](#estilo)
- [Seguridad y privacidad](#seguridad-y-privacidad)
- [Calidad: cómo se prueba](#calidad-cómo-se-prueba)
- [Puesta en marcha local](#puesta-en-marcha-local)
- [Demo del asistente](#demo-del-asistente)
- [Evals del asistente](#evals-del-asistente)
- [Agente de la Biblioteca](#agente-de-la-biblioteca)
  - [Evals del agente](#evals-del-agente)
  - [Servidor MCP](#servidor-mcp)
- [Despliegue en producción](#despliegue-en-producción)
- [API](#api)
- [Estructura del repositorio](#estructura-del-repositorio)
- [Hoja de ruta](#hoja-de-ruta)
- [Autor](#autor)

---

## El problema

En un centro de salud la información interna circula por canales que no fueron pensados para eso:

- **Grupos de WhatsApp** donde lo importante se pierde entre mensajes, no queda registro de quién leyó un cambio de horario y se mezclan datos personales con temas de trabajo.
- **Carteleras en papel** que nadie actualiza y que el turno noche no ve.
- **Pedidos entre áreas de palabra o por mensaje**, sin plazo, sin responsable y sin forma de saber si quedaron resueltos.
- **Protocolos en carpetas compartidas**, con versiones vencidas conviviendo con las vigentes.
- **Personal de maestranza y limpieza** que muchas veces queda afuera de las herramientas digitales porque están diseñadas para otros perfiles.

El costo no es solo de comodidad: un cambio de protocolo que no se leyó, o una interconsulta que quedó olvidada, impactan directamente en la atención.

## La propuesta

Centro Conectado ordena esa comunicación con una regla simple: **lo oficial va por la app y WhatsApp queda para lo urgente.**

- **Trazabilidad.** Los avisos importantes piden confirmación de lectura, y quien publica ve quién leyó y quién falta.
- **Plazos y responsables.** Cada pedido entre áreas tiene prioridad, plazo (24 h, 72 h o 7 días), estado e historial completo.
- **Vigencia obligatoria.** Avisos y documentos vencen solos (30 días por defecto, 180 como máximo), y quien los publicó recibe un aviso tres días antes para renovarlos.
- **Inclusión real.** El personal de maestranza tiene una vista simplificada con íconos grandes, texto de 19 px o más, botones de 56 px o más y solo cuatro opciones.
- **Sin instalación.** Funciona en cualquier celular con navegador, en la PC de un consultorio o en la tablet de la sala de descanso.
- **Sin datos de pacientes, por diseño.** No existe ningún campo para cargarlos. Más detalle en [Seguridad y privacidad](#seguridad-y-privacidad).

## Qué resuelve, módulo por módulo

| Módulo | Qué hace |
|---|---|
| **Áreas** | El centro se organiza en 20 áreas. En el primer ingreso cada persona confirma la suya o elige otra. Después, Mi puesto no ofrece cambiarla: se le pide al referente. El cambio sigue siendo posible una vez por día con el código de acceso del área nueva, que exige el backend. Las de conducción y docencia las asigna Gestión. Elegir un área no cambia el rol ni los permisos, y cada cambio queda registrado. |
| **Inicio** | Todo lo del día en una pantalla: avisos fijados y de lectura obligatoria con "Marcar como leído", agenda de hoy, novedades, pedidos pendientes del área y avance de tareas. Desde Inicio se abren Pedidos y Buzón (con su contador), Publicar y Gestión (solo con permiso) y Mi cuenta. |
| **Avisos** | Tres tipos: novedad, cambio de horario y urgente (los dos últimos notifican al sector). Se pueden fijar, pedir confirmación de lectura y dirigir a todo el centro o a sectores. Cada tipo lo publica quien tiene la facultad o el rol que lo habilita ([quién publica qué](#quién-publica-qué)). Incluye panel de lecturas con porcentaje y lista de pendientes, y renovación o baja. |
| **Agenda** | Vista semanal de eventos, capacitaciones, ateneos y reuniones, con recordatorio automático configurable. Filtro **Mi sector** (por defecto) o **Todo el Centro**, aplicado por el backend. Los cambios de horario aparecen el día que rigen, enlazados a su aviso. La reunión del equipo de gestión de los miércoles la ven solo referentes y Dirección. "Agregar a mi calendario" exporta un `.ics` para que el celular ponga la alarma. |
| **Mi puesto** | Checklist diario y semanal por sector y puesto, con ícono por tarea. Muestra el avance del día, el contacto del referente con botón de llamada y los protocolos del sector. El referente ve en tiempo real el avance de cada persona. |
| **Pedidos entre áreas** | Pedidos e interconsultas con código (`PED-000123`), prioridad y plazo. Siguen el circuito pendiente, en curso y resuelto o rechazado (con motivo obligatorio), y quien pidió puede cancelarlo. Bandejas de recibidos y enviados, y tablero general para Dirección con los vencidos. |
| **Buzón** | Consultas, sugerencias y reclamos con plazo de respuesta de 72 h. El **anonimato es real**: si se elige, el sistema no guarda ni autor ni sector, y el seguimiento se hace con un código único. |
| **Equipo** | Organigrama del Centro (con zoom y también en texto), directorio con búsqueda, teléfono, interno, WhatsApp y mail, y la tabla "A quién acudir" por tema: algunas filas llevan al área de quien consulta o directo al Buzón. La ruta vieja `/quien-es-quien` redirige acá. |
| **Biblioteca** | Protocolos, manual de inducción, reglamentos, documentación institucional (incluidos los Valores del Centro) y kit de bienvenida, con categoría, versión, vigencia y marca de "por vencer". |
| **Notificaciones** | Bandeja in-app con contador en la campanita. Avisa de urgentes, cambios de horario, pedidos nuevos o actualizados, respuestas del buzón, recordatorios de agenda y contenido por vencer, y los lunes a las 8:00 envía un resumen semanal. |
| **Gestión** | Según permisos: responder el buzón, armar el checklist de cada sector, ver el tablero de pedidos y administrar usuarios (alta, contraseña temporal, baja y facultades de publicación). |

## Una app, seis experiencias: roles y vistas

| Rol | Vista | Además de lo básico, puede… |
|---|---|---|
| **Dirección** (también Subgerencia) | Completa | Todo: publicar cualquier tipo para cualquier área o todo el Centro, moderar lo publicado, ver lecturas, gestionar el buzón, la biblioteca, los usuarios y el tablero de pedidos. |
| **Calidad y comunicación** | Completa | Moderar lo publicado (renovar y quitar avisos y eventos de otros), ver lecturas, el buzón, la biblioteca, los usuarios y el tablero de pedidos. Publica según sus [facultades](#quién-publica-qué). No crea usuarios de Dirección. |
| **Referente de sector** | Completa | Publicar novedades, urgentes, eventos y reuniones **solo para su sector**, armar el checklist de su sector, seguir el avance y ver quién leyó lo que publicó. |
| **Profesional** / **Administrativo** | Completa | Lo básico, más lo que habiliten sus [facultades](#quién-publica-qué). |
| **Maestranza** | **Simple** | Lo básico, con íconos grandes, texto breve y 4 botones: Inicio, Mi puesto, Pedidos y Buzón. |

**Lo básico, para todos:** leer y confirmar avisos, ver la agenda, tildar sus tareas, hacer y seguir pedidos, escribir al buzón (con opción anónima) y consultar el equipo y la biblioteca.

**Navegación.** En la vista completa, la barra es fija e igual para todos los roles: **Inicio, Mi puesto, Agenda, Biblioteca y Equipo** (abajo en el celular, a la izquierda desde una pantalla ancha). Pedidos, Buzón, Publicar, Gestión y Mi cuenta se abren desde Inicio; Publicar y Gestión aparecen solo para quien tiene permiso. Maestranza conserva sus 4 botones grandes.

### Quién publica qué

El rol marca la jerarquía y el alcance. Además, Gestión → Usuarios asigna **facultades de publicación a personas concretas**, no a roles:

| Facultad | Habilita, para todo el Centro o las áreas que elija |
|---|---|
| Publica cambios de horario | Avisos de cambio de horario |
| Publica novedades y protocolos | Novedades, y eventos y reuniones de la Agenda |
| Publica capacitaciones | Capacitaciones de la Agenda |
| Publica urgentes | Avisos urgentes, que notifican al momento |

La regla, en el backend (`ReglasPublicacion` y `AlcancePublicacionService`):

- **Dirección** (y Subgerencia, que lleva el rol Dirección): todo, a todo el Centro.
- **Con la facultad** de ese tipo: ese tipo, a todo el Centro o a las áreas que elija.
- **Referente sin facultad:** novedades, urgentes, eventos y reuniones, solo para su área. Nunca cambios de horario ni capacitaciones.
- **Calidad, profesional, administrativo y maestranza sin facultad:** no publican.
- **Moderar** (renovar y quitar avisos de otros, y quitar sus eventos) es un permiso aparte, `MODERAR_AVISOS`, que tienen Dirección y Calidad. Quien publica maneja lo suyo; si pierde la facultad, puede quitar lo que publicó pero no renovarlo.

Las facultades **no viajan en el JWT**: el backend las lee de la base en cada pedido, así un cambio rige enseguida, sin volver a entrar. Sin permiso, la API responde 403 con un mensaje que dice qué facultad falta. `@PreAuthorize` sigue siendo la primera barrera (puede publicar algún tipo), y el servicio valida tipo y destino. Cada asignación y cada baja quedan en una auditoría con quién y cuándo (`facultades_auditoria`, migración V6). En la app, Publicar muestra solo los tipos y destinos permitidos, y no aparece para quien no publica ni modera.

**Decisiones a confirmar con el Centro** (la demo usa estos valores):

- Los cambios de horario los publica solo quien tiene la facultad, no los referentes.
- Los urgentes los publican Dirección, Subgerencia, quien tenga la facultad y el referente para su propia área.
- Un cambio de horario lleva la fecha desde la que rige (obligatoria solo para ese tipo, `avisos.rige_desde`, migración V7) y aparece en la Agenda ese día, derivado del aviso: no se copia a la tabla de eventos y se edita desde el aviso.
- La reunión del equipo de gestión es los miércoles y la ven solo referentes y Dirección (`eventos.solo_referentes`). La Agenda no tiene recurrencia: el seed carga las próximas semanas.
- En el organigrama, las áreas de línea punteada tienen la ubicación a confirmar: Gestión de calidad (incluye comunicación), Capacitación y docencia (DICAD), Investigación y protocolos, Técnico y Mantenimiento. La Comisión directiva y el apoyo externo en comunicación figuran como externos.
- Subgerencia publica como Dirección: lleva ese rol, sin un rol nuevo.
- Calidad publica por facultades, como cualquier persona, y conserva la moderación.
- En la Agenda, las capacitaciones van con su facultad, y los eventos y reuniones con la de novedades. El referente publica eventos y reuniones para su área.
- Con una facultad se publica ese tipo a cualquier destino: todo el Centro o las áreas que se elijan.

La interfaz se adapta al rol, pero **los permisos los controla el servidor en cada operación**. Un botón oculto no es un control de acceso, y las pruebas lo verifican intentando las operaciones prohibidas directamente contra la API.

## Capturas

Las capturas las genera la suite de pruebas de punta a punta contra el sistema real con datos de demostración ([`frontend-next/tests/e2e/capturas`](frontend-next/tests/e2e/capturas)).

| Maestranza: Inicio (vista simple) | Maestranza: Mi puesto | Referente: alcance de publicación |
|---|---|---|
| <img src="frontend-next/tests/e2e/capturas/maestranza-inicio.png" width="260" alt="Inicio en vista simple para maestranza"> | <img src="frontend-next/tests/e2e/capturas/maestranza-mi-puesto.png" width="260" alt="Checklist del puesto con avance"> | <img src="frontend-next/tests/e2e/capturas/referente-publicar-kinesiologia.png" width="260" alt="Error de alcance al publicar para otro sector"> |

| Dirección: Inicio | Dirección: Gestión del buzón | Dirección: detalle de pedido |
|---|---|---|
| <img src="frontend-next/tests/e2e/capturas/direccion-inicio.png" width="260" alt="Inicio de Dirección"> | <img src="frontend-next/tests/e2e/capturas/direccion-gestion.png" width="260" alt="Gestión del buzón"> | <img src="frontend-next/tests/e2e/capturas/direccion-pedidos-detalle.png" width="260" alt="Detalle de pedido con historial"> |

| Equipo: organigrama | Terapista: Agenda de su sector | Dirección: Agenda de todo el Centro |
|---|---|---|
| <img src="frontend-next/tests/e2e/capturas/direccion-equipo.png" width="260" alt="Equipo con el organigrama del Centro"> | <img src="frontend-next/tests/e2e/capturas/terapista-agenda-sector.png" width="260" alt="Agenda filtrada por Mi sector"> | <img src="frontend-next/tests/e2e/capturas/direccion-agenda-centro.png" width="260" alt="Agenda de todo el Centro con la reunión del equipo de gestión"> |

## Arquitectura

```mermaid
flowchart LR
    subgraph Usuario["Celular · PC · Tablet"]
        N[Navegador]
    end
    subgraph Front["Frontend · Next.js 16"]
        P[proxy.ts<br/>protege rutas]
        S[Server Components<br/>carga inicial]
        R["/api/session<br/>login · logout"]
        X["/api/proxy/*<br/>agrega el token"]
    end
    subgraph Back["Backend · Spring Boot 3.5"]
        F[Filtro JWT<br/>+ tokens revocados]
        C[Controllers → Services<br/>reglas y permisos]
        J[Jobs programados]
    end
    DB[(PostgreSQL 16<br/>Flyway)]

    N -- "cookie HttpOnly" --> P --> S
    N --> R
    N --> X
    S -- "Bearer JWT" --> F
    R -- "login" --> C
    X -- "Bearer JWT" --> F --> C --> DB
    J --> DB
```

**El navegador nunca habla con el backend directamente ni ve el token.** El servidor de Next.js guarda el JWT en una cookie `HttpOnly` y es el único que llama a la API. Por eso el backend puede quedar en la red interna, sin exposición a Internet.

### Stack

| Capa | Tecnología | Por qué |
|---|---|---|
| Backend | **Java 21, Spring Boot 3.5**, Spring Security, Spring Data JPA | Ecosistema maduro y estándar en salud y gobierno, fácil de mantener por equipos locales. |
| Autenticación | JWT (jjwt 0.12) stateless, 12 h, con lista de revocación | Escala sin sesión en servidor. El logout invalida el token de verdad. |
| Base de datos | **PostgreSQL 16** (H2 en desarrollo), migraciones con **Flyway** | Esquema versionado y reproducible. Nunca se edita una migración aplicada. |
| Documentación de API | springdoc / **Swagger UI** | Contrato navegable y probable desde el navegador. |
| Frontend | **Next.js 16** (App Router, Cache Components), **React 19**, **TypeScript strict** | Render en servidor, rutas protegidas y streaming. Sin `any` en todo el código. |
| Estilos | **Tailwind CSS 4** con tokens propios (bordó y grises) y tipografía **Figtree** | Identidad visual del Centro con contraste AA verificado por tests. Movimiento con CSS y View Transitions, sin librerías. Ver [Estilo](#estilo). |
| Estado y formularios | **Zustand** (solo sesión y contador), **Zod** (validación) | Los mensajes de Zod son idénticos a los del backend: el error se ve igual venga de donde venga. |
| Agente | **Python 3.12, FastAPI**, httpx, SDK de MCP 1.x | Servicio aparte para el agente de la Biblioteca. Habla con el backend solo por HTTP, con el JWT de la persona, y con Gemini por HTTP, sin SDK, igual que el backend. Incluye un servidor MCP para usarlo desde un cliente MCP. |
| Pruebas | **JUnit + MockMvc**, **Vitest**, **Playwright**, **pytest** | Del servicio a la pantalla, contra el sistema real. |

### Organización del código

- **Backend por módulo** (`usuarios`, `avisos`, `agenda`, `notificaciones`, `puesto`, `pedidos`, `buzon`, `biblioteca`, `inicio`, `jobs`). Cada uno tiene entidad, repository, service (reglas y permisos), controller (solo HTTP) y DTOs `record`. Las excepciones de dominio pasan por un manejador global con un formato único de error: `{ status, mensaje, campos }`.
- **Frontend por pantalla** (`src/features/<pantalla>`). Cada pantalla combina un Server Component para la carga inicial, un Client Component para las acciones y un schema Zod para sus formularios. El cliente HTTP es uno solo (`src/lib/api`), con un archivo de endpoints por módulo y los tipos de todos los DTOs en `src/lib/tipos.ts`.

### Procesos automáticos

| Cuándo | Qué hace |
|---|---|
| Cada minuto | Envía los recordatorios de agenda. |
| Todos los días a las 7:00 | Avisa a cada autor lo que vence en 3 días y a Dirección los mensajes del buzón fuera de plazo. |
| Lunes a las 8:00 | Envía a cada persona el resumen semanal: avisos, agenda y pedidos pendientes y vencidos. |
| Todos los días a las 3:00 | Limpia los tokens revocados que ya vencieron. |

## Estilo

### Paleta

Todos los colores son tokens: variables CSS en [`app/globals.css`](frontend-next/app/globals.css), expuestas como colores de Tailwind en [`tailwind.config.mts`](frontend-next/tailwind.config.mts). Ningún componente usa un color suelto. Hay dos excepciones, que llevan el mismo valor que su token:

- `themeColor` en `app/layout.tsx`: la metadata no puede leer variables CSS.
- [`public/organigrama.svg`](frontend-next/public/organigrama.svg): es un archivo estático.

| Token | Valor | Uso |
|---|---|---|
| `primario` | `#A8152E` bordó | Botones principales, enlaces, foco, pantalla activa, Dirección |
| `primario-hover` | `#86101F` | Botón principal al pasar el puntero |
| `primario-fondo` | `#FBEAEC` | Fondos suaves con acento bordó |
| `tinta` | `#26262A` | Texto |
| `tinta-suave` | `#575759` | Texto secundario |
| `pared` | `#F4F4F5` | Fondo de la app |
| `pared-2` | `#E4E4E7` | Bloques neutros, esqueletos |
| `papel` | `#FFFFFF` | Tarjetas y diálogos |
| `borde` | `#8A8A93` | Bordes de campos y controles |
| `error`, `ok`, `info`, `alerta`, `violeta` | `#B3261E`, `#1B6E48`, `#2C5282`, `#8A5300`, `#5B2D82` (cada uno con su fondo) | Mensajes y etiquetas de estado |

Cada rol tiene su color, que se ve en el encabezado y en las tarjetas del login:

| Rol | Color |
|---|---|
| Dirección | `#A8152E` |
| Comunicación | `#7A1F5C` |
| Referente | `#2D5F5D` |
| Profesional | `#3E4B7A` |
| Administrativo | `#8A4513` |
| Maestranza | `#E3B341` |

El ocre de Maestranza no da contraste con texto blanco, así que su encabezado lleva texto `tinta`.

La tipografía es **Figtree**. Se carga con `next/font`, servida desde la propia app y con `display: swap`.

Los botones miden 48 px de alto, o 44 px en su tamaño chico. En la vista simple de Maestranza miden 60 y 56 px. El foco visible es un contorno bordó de 3 px. Sobre el encabezado de color, el contorno toma el color del texto.

### Contraste (WCAG 2.1)

El test [`contraste.test.ts`](frontend-next/tests/unit/contraste.test.ts) lee los tokens de `globals.css` y calcula los ratios con la fórmula de WCAG. Si alguien cambia un tono y un par queda por debajo, el test falla. Los mínimos son 4,5:1 para texto (AA) y 3:1 para componentes de interfaz. Ningún tono del PDF necesitó ajuste.

| Par | Ratio | Mínimo |
|---|---|---|
| Bordó `#A8152E` sobre fondo `#F4F4F5` | 6,80 | 4,5 |
| Bordó sobre blanco | 7,47 | 4,5 |
| Texto blanco sobre bordó | 7,47 | 4,5 |
| Texto blanco sobre bordó hover `#86101F` | 9,96 | 4,5 |
| Gris `#575759` sobre `#F4F4F5` (texto chico) | 6,56 | 4,5 |
| Gris `#575759` sobre blanco | 7,21 | 4,5 |
| Gris `#575759` sobre `#E4E4E7` | 5,68 | 4,5 |
| Texto `#26262A` sobre `#F4F4F5` | 13,71 | 4,5 |
| Texto `#26262A` sobre blanco | 15,07 | 4,5 |
| Texto `#26262A` sobre `#E4E4E7` | 11,88 | 4,5 |
| Texto `#26262A` sobre `#FBEAEC` | 12,98 | 4,5 |
| Bordó sobre `#FBEAEC` | 6,43 | 4,5 |
| Bordó hover sobre `#FBEAEC` (organigrama) | 8,58 | 4,5 |
| Error `#B3261E` sobre `#FDECEC` | 5,72 | 4,5 |
| Ok `#1B6E48` sobre `#E6F2EB` | 5,42 | 4,5 |
| Info `#2C5282` sobre `#E9EFF7` | 6,89 | 4,5 |
| Alerta `#8A5300` sobre `#FFF4DB` | 5,79 | 4,5 |
| Violeta `#5B2D82` sobre `#F1EAF7` | 8,33 | 4,5 |
| Texto blanco sobre `#26262A` | 15,07 | 4,5 |
| Texto blanco sobre Comunicación `#7A1F5C` | 9,64 | 4,5 |
| Texto blanco sobre Referente `#2D5F5D` | 7,23 | 4,5 |
| Texto blanco sobre Profesional `#3E4B7A` | 8,43 | 4,5 |
| Texto blanco sobre Administrativo `#8A4513` | 7,14 | 4,5 |
| Texto `#26262A` sobre Maestranza `#E3B341` | 7,75 | 4,5 |
| Borde `#8A8A93` sobre blanco | 3,42 | 3 |
| Borde `#8A8A93` sobre `#F4F4F5` | 3,11 | 3 |

### Movimiento

El movimiento se hace con CSS y con la API de View Transitions, sin librerías. Las duraciones van de 150 a 300 ms y son tokens, igual que el easing:

- Duraciones: `--dur-corta` (150 ms), `--dur-media` (220 ms) y `--dur-larga` (300 ms).
- Easing: `--ease` para lo que entra y `--ease-salida` para lo que se va.

Lo que se anima seguido solo usa `transform` y `opacity`. Ninguna animación bloquea la interacción.

| Dónde | Qué |
|---|---|
| Cambio de pantalla | Crossfade con el `<ViewTransition>` de React 19 en el layout de la app. Si el navegador no tiene View Transitions, la pantalla cambia sin animación. |
| Barra de navegación | Un indicador se desliza desde el ítem que se deja hasta el activo. Si JavaScript no cargó o el sistema usa colores forzados, queda la marca fija. |
| Diálogos (`ModalCodigoArea` y los demás `<dialog>`) | Entrada con fade y escala desde 0,96, con `@starting-style`. La salida es suave: el diálogo se desmonta recién cuando termina. El fondo se oscurece y se difumina con `backdrop-filter`. |
| Listas (tareas de Mi puesto, avisos de Inicio, Agenda, Pedidos, Notificaciones) | Aparición escalonada corta al cargar: 30 ms entre ítems y como máximo 180 ms. |
| Mi puesto | Al tildar una tarea, el check se dibuja y la barra de avance se llena con una transición. |
| Secciones que se despliegan (`Plegable`: "Nuevo pedido", "Agregar documento", "Nuevo usuario" y otras) | La altura se anima hasta `auto` con `interpolate-size` y `::details-content`, con un fade del contenido. |
| Pestañas de Equipo | El panel cambia de altura animado y el contenido nuevo entra con un fade. |
| Carga | Esqueletos con un brillo suave en lugar de "Cargando…". Los lectores de pantalla siguen oyendo el texto, con `role="status"`. |
| Confirmaciones | Toasts que entran desde abajo, en una región `aria-live`, como "Aviso publicado", "Pedido … enviado" y "Área desbloqueada". Duran 4 segundos y salen con un fade. |
| Tarjetas y botones | Elevación leve al pasar el puntero y escala 0,98 al presionar. |

Con **`prefers-reduced-motion: reduce`** se apaga todo el movimiento no esencial. Ese bloque va al final de `globals.css` y lleva las animaciones y transiciones a 0,01 ms, sin demoras, también las del fondo de los diálogos y los plegables. Además apaga las View Transitions y el brillo de los esqueletos. Los cambios de estado siguen ocurriendo, pero sin animar.

La **vista simple de Maestranza** prioriza la claridad sobre el efecto:

- **Quedan:** el fade de los diálogos y los toasts, el check y la barra de avance.
- **Se apagan:** el crossfade entre pantallas, el escalonado, la escala de los diálogos, las elevaciones y el brillo de los esqueletos.

Playwright corre con `reducedMotion: 'reduce'`, para que las capturas sean estables. [`movimiento.spec.ts`](frontend-next/tests/e2e/movimiento.spec.ts) tiene dos pruebas:

- Con `reduce`, recorre la navegación, las pestañas de Equipo, la barra de avance, el cuadro del código y un plegable, y verifica que no quede ninguna transición ni animación activa.
- Sin `reduce`, como control, verifica que esas mismas transiciones duren lo que dicen los tokens.

## Seguridad y privacidad

**Sin datos de pacientes, por diseño.** El modelo de datos no tiene ningún campo para nombres, DNI ni historia clínica. Si un pedido necesita referirse a un paciente se usa "habitación 12" o "ver HC", y la pantalla lo recuerda junto al campo. El sistema queda así fuera del tratamiento de datos de salud, que la Ley 25.326 de Protección de Datos Personales considera sensibles.

| Riesgo | Cómo se mitiga |
|---|---|
| Robo de sesión por XSS | El JWT vive en una cookie `HttpOnly` y `SameSite=Lax` (con `Secure` en producción), así que el JavaScript del navegador nunca lo ve. No se usa `dangerouslySetInnerHTML`: todo dato del servidor se muestra como texto. |
| CSRF | Además de `SameSite=Lax`, el proxy rechaza toda operación que no sea GET si viene de otro origen. |
| Sesión que sigue viva después de salir | **Logout real**: el id del token (`jti`) queda revocado en el servidor hasta su vencimiento. |
| Acceso por rol | `@PreAuthorize` en cada endpoint y reglas de alcance en los servicios: un referente solo publica y gestiona su sector, y cada tipo de aviso o evento pide su facultad (leída de la base, no del token). Ocultar un botón no es control de acceso. |
| Fuerza bruta en el login | Después de 5 intentos fallidos, el usuario queda bloqueado 10 minutos. |
| Redirecciones abiertas | El parámetro `volver` solo acepta rutas propias, validadas incluso decodificadas. |
| Manipulación de rutas al backend | El proxy solo reenvía segmentos con caracteres seguros (nada de `..` ni `%2F`). |
| Anonimato del buzón | Si el mensaje es anónimo no se guardan autor ni sector. El código de seguimiento (10 caracteres, `SecureRandom`) es la única forma de verlo, y solo se recuerda en el dispositivo que lo envió. |
| Contraseñas | Se guardan con BCrypt. El primer ingreso y toda contraseña temporal obligan a cambiarla. |

## Calidad: cómo se prueba

**889 pruebas automáticas, más una matriz parametrizada de 850 casos de permisos.** **871 corren en CI** en cada push a `main` y en cada pull request, junto con la matriz: backend, integración, Vitest, el agente y sus evals de nivel 1. Las **18 de Playwright se corren a mano**, porque necesitan el backend levantado. En Windows sin permisos para crear enlaces simbólicos se saltea una del backend. **Cómo se compone el total:** 191 del backend + 60 de integración + 254 de Vitest + 287 del agente + 79 de evals del agente = 871 en CI, más 18 de Playwright = 889. La matriz de 850 casos no está en ese total. Por eso `mvn verify` informa otros números: 1041 unitarios (los 191 más los 850 de la matriz) y 60 de integración.

| Nivel | Herramienta | Cantidad | En CI | Qué cubre |
|---|---|---|---|---|
| Backend | JUnit 5 + MockMvc | 191 tests (en Windows se saltea 1) + una matriz parametrizada de 850 casos | Sí | Quién publica qué: la matriz de `AlcancePublicacionServiceTest` (840 combinaciones de rol × facultad × tipo × destino, con el ateneo como tipo nuevo; 6 casos de moderación por rol y 4 casos con nombre), y de punta a punta el 403 sin permiso, el 201 con facultad, asignar y quitar facultades solo desde Gestión y su auditoría. Agenda: el filtro Mi sector / Todo el Centro, la reunión del equipo de gestión solo para referentes y Dirección, los cambios de horario el día que rigen y la fecha obligatoria solo para ese tipo. Equipo: las filas de a quién acudir, los contadores de los accesos de Inicio y los Valores del Centro (visibles para todos, con PDF y sin indexar). Login y bloqueo, permisos por rol, circuito de pedidos, anonimato del buzón, elección de área e invalidación de sesiones, cambio de área con código (403 sin código o con uno incorrecto, exentos la primera elección y confirmar la misma, 429 con el contador compartido con "Ver otra área"), código de acceso a otras áreas (403 sin desbloqueo, solo lectura, 429 con Retry-After), y el asistente: fragmentado, detector de datos de pacientes, límites con Retry-After, búsqueda de fragmentos sin texto en logs ni métricas, proveedor de IA y cálculo de la calibración. |
| Integración | Testcontainers + PostgreSQL con pgvector | 60 | Sí | Migraciones (incluida V7), el filtro de la Agenda en PostgreSQL, la vigencia de los documentos con la JVM en UTC (el listado y el asistente coinciden en el borde de vencimiento y las columnas guardan la hora local argentina), indexación, permisos dentro del SQL de la búsqueda, endpoints del asistente (preguntas y fragmentos, con el límite compartido) y [evals de búsqueda](#evals-del-asistente). Necesitan Docker. |
| Lógica del frontend | Vitest | 254 | Sí | Estilo: el contraste WCAG de cada par de tokens, los toasts (región `aria-live`, salida y reemplazo), los esqueletos (texto para lectores de pantalla), la espera de las animaciones antes de cerrar un diálogo y el panel con altura animada. La navegación (barra fija de 5, maestranza con 4, pantalla actual marcada), los accesos de Inicio según permisos y contadores, el filtro de la Agenda, Equipo (pestañas, organigrama con zoom y en texto, tabla de a quién acudir), la fecha «Rige desde» en Publicar. Las casillas de facultades en Gestión → Usuarios (descripción asociada, guardar, historial), el selector de tipos y destinos filtrado en Publicar, las facultades en las tarjetas del login. Menús y permisos por rol, fechas, redirecciones, cliente HTTP, proxy (incluido el 404 de la ruta de fragmentos, el reenvío de Retry-After y el desbloqueo de áreas en `X-Acceso-Area`), schemas Zod, el chat del asistente, el selector de usuarios de prueba, el cuadro del código de acceso (foco, aria-live, hora de reintento con Retry-After) "Ver otra área" en Mi puesto (sin desbloqueo no se muestra nada, vencimiento, 403 del backend) y Cambiar de área (Mi puesto sin el enlace en las dos vistas, el cuadro del código, error y reintento, 429 con la hora, cancelar, los exentos sin código, y el botón que nunca queda cargando después de un error o de un cambio). |
| Agente | pytest | 287 | Sí | Tope de búsquedas aplicado por código, 429 con Retry-After sin esperas ni reintentos, respuesta parcial, cortes ante 400, citas validadas, logs y trazas sin texto, el adaptador de Gemini contra un transporte simulado, el contrato con los DTO y mensajes del backend, y una tanda de preguntas contra el backend simulado. Del [servidor MCP](#servidor-mcp): la herramienta con un cliente MCP en memoria, el token (ausente, vencido, mal formado) y adónde viaja, la URL del agente, proxies del entorno con un proxy espía, el bloqueo de `.env` y el proceso real por stdio. Del arranque del agente: la validación de `GEMINI_API_KEY` (limpieza, rechazo y mensajes sin el valor) y el código de salida. |
| Evals del agente | pytest | 79 | Sí | 29 son los [evals de nivel 1](#evals-del-agente), uno por pregunta: la lógica del agente con un backend y un modelo simulados. Las otras 50 prueban los evals mismos: que un cambio de formato en el archivo de casos de Java falle, el reporte, y el corredor del nivel 2 (límites, cortes, casos no evaluados, fugas) sin red. |
| Navegador real | Playwright (Chromium) | 18 | No, a mano | Ver el detalle abajo. |

Los escenarios de Playwright:

- **Dirección** recorre todas las pantallas sin errores en la consola, con la barra fija de 5 y los accesos de Inicio (Pedidos, Buzón, Publicar, Gestión y Mi cuenta). `/quien-es-quien` redirige a Equipo, que muestra el organigrama, el directorio y a quién acudir. En la Agenda, con «Todo el Centro», ve la reunión del equipo de gestión. Publica un aviso y lo ve en Inicio. Después **maestranza** lo marca como leído y su campanita baja, en pantalla y en el servidor.
- **Maestranza**, en un celular de 390×844, tiene una barra de 4 botones con objetivos táctiles de 56 px o más, y en Inicio solo el enlace a Mi cuenta. En Mi puesto ve su área sin el enlace a Cambiar de área. Tilda y destilda una tarea, y si intenta publicar es rechazada.
- **Cerrar sesión** deja inválido el token aunque alguien lo hubiera copiado.
- **Referente de Neurorehabilitación** elige Traumatología en Gestión → Tareas: el backend le niega las tareas hasta que ingresa el código de acceso, con un código incorrecto ve el error, y con `123CENTRO` ve el área en solo lectura.
- **Terapista** (profesional) tiene la misma barra y, en Inicio, solo Pedidos, Buzón y Mi cuenta. Su Agenda abre en «Mi sector» con el ateneo de su área; con «Todo el Centro» suma lo general, y la reunión del equipo de gestión no le llega ni pidiéndola directo a la API.
- **Terapista** elige "Ver otra área" en Mi puesto: el área queda bloqueada y se abre el cuadro del código con el foco en el campo. Esc lo cierra y "Ingresar código" lo reabre. Con un código incorrecto y Enter ve el error; con `123CENTRO` ve las tareas y el avance en solo lectura, con el vencimiento, y vuelve a su área.
- **Cambiar de área** (una persona administrativa que Dirección da de alta para la prueba y desactiva al final, así se puede repetir sin tocar los usuarios de demo): en el primer ingreso confirma su área sin código. Si manda el cambio directo a la API sin código recibe 403. Mi puesto no tiene el enlace a Cambiar de área, solo "Para cambiar de área, pedíselo a tu referente". Abriendo `/elegir-area` por URL elige otra y se abre el cuadro del código: con uno incorrecto ve el error y puede reintentar, y con `123CENTRO` vuelve a Mi puesto con el área nueva. En una segunda visita, el botón "Guardar mi área" no queda cargando: el backend responde que ya cambió hoy y muestra cuándo puede volver a hacerlo.
- **Administración** abre Publicar desde Inicio y publica un cambio de horario para todo el Centro con su facultad (solo ve ese tipo). Sin «Rige desde» no se publica; con la fecha, otra área lo recibe en Inicio y lo ve en su Agenda ese día, enlazado al aviso. Un **referente** no tiene ese tipo en el selector, y si lo manda directo a la API recibe 403 con el mensaje de la facultad que falta.
- **Referente de Neurorehabilitación** publica para su área. Si se manipula el formulario para publicar en Traumatología, el error aparece en su campo y la API lo rechaza igual.
- **Asistente de la Biblioteca:** pregunta y ve la cita con su PDF, hace dos preguntas seguidas, usa el chat en un celular y comprueba que otro sector no puede abrir ese PDF. Las respuestas del asistente se simulan; los PDF se sirven de verdad.
- **Movimiento:** con `reduce` no queda ninguna transición ni animación activa en la navegación, las pestañas, la barra de avance, el diálogo y su fondo ni en un plegable. Sin `reduce`, como control, cada una dura lo que marca su token. Ver [Estilo](#estilo).

**En CI** ([`ci.yml`](.github/workflows/ci.yml)), cada push a `main` y cada pull request corren `mvn verify` (unitarias, integración con Testcontainers y evals de nivel 1, con su reporte como artifact) y, en el frontend, typecheck, lint, Vitest y build, y en el agente, pytest, que incluye sus evals de nivel 1, también con su reporte como artifact. Playwright y el nivel 2 de los evals, tanto el del asistente como el del agente, se corren a mano.

## Puesta en marcha local

**Requisitos:** JDK 21, Maven 3.9 o superior y Node.js 22. Docker es opcional, solo para PostgreSQL.

```bash
# 1. Backend (perfil dev: H2 en archivo + datos de demostración)
cd backend
mvn spring-boot:run                      # http://localhost:8080 · Swagger: /swagger-ui.html

# 2. Frontend
cd frontend-next
npm install
MODO_DEMO=true npm run dev               # http://localhost:3000 · en PowerShell: $env:MODO_DEMO="true"; npm run dev
```

Con `MODO_DEMO=true`, la pantalla de ingreso muestra el **selector de usuarios de prueba**: una tarjeta por persona, con nombre, rol, puesto, área y sus facultades de publicación, y una marca de "Modo demo". Al elegir una tarjeta se completan el usuario y la contraseña de demostración y se entra con un clic. Sin `MODO_DEMO=true` (sin definir o con cualquier otro valor, también en desarrollo) el selector no aparece y la contraseña de demo no llega al navegador: solo la conoce el servidor de Next, que la pasa a la página de login cuando el modo demo está prendido. `INICIAR-DEMO.cmd` lo prende si no está definido. Todos los usuarios de demostración usan la contraseña `Centro2026!`:

| Usuario | Rol | Área | Facultad de publicación |
|---|---|---|---|
| `direccion` | Dirección | Dirección General | (publica todo por rol) |
| `comunicacion` | Calidad y comunicación | Gestión de calidad y comunicación | Publica novedades y protocolos |
| `referente.neuro` / `terapista` | Referente / Profesional | Neurorehabilitación · Adultos | |
| `referente.trauma` / `kinesio` | Referente / Profesional | Traumatología | |
| `administracion` | Administrativo | Administración y recepción | Publica cambios de horario |
| `docencia` | Profesional | DICAD | Publica capacitaciones |
| `referente.mae` / `maestranza` | Referente / Maestranza (vista simple) | Mantenimiento y maestranza | |
| `ingresante` | Profesional (primer ingreso: confirma su área) | Neurorehabilitación · Pediátrica | |

Las facultades las carga el `DataSeeder` (solo con `app.seed=true`), asignadas por Dirección, y quedan en la auditoría.

### Código de acceso a otras áreas (solo demo)

Cada persona ve las tareas y el avance de su propia área. Para ver los de **otra área**, en solo lectura y sin cambiarse de área, se elige el área en **Mi puesto → Ver otra área** (cualquier persona, salvo la vista simple de maestranza) o en **Gestión → Tareas** (referentes), y aparece un cuadro que pide el **código de acceso**. En la demo es **`123CENTRO`**. Dirección y Calidad ven todas las áreas sin código.

"Ver otra área" no es "Cambiar de área": no cambia el área de la persona. Mientras no se desbloquea, la pantalla no muestra nada del área, solo el aviso "Esta área requiere código de acceso". Desbloqueada, muestra "Viendo [Área] (solo lectura) · vence en N min" y "Volver a mi área", sin botones para agregar ni quitar. Si el desbloqueo vence o el backend responde 403, vuelve a pedir el código. Con `MODO_DEMO=true`, el aviso dice que es una demo y cuál es el código (lo toma de `CODIGO_ACCESO_AREA`, o `123CENTRO` si no está definida): es solo una pista, el código lo valida el backend.

**Cambiar de área** no tiene enlace en Mi puesto: después de la primera elección, Mi puesto dice "Para cambiar de área, pedíselo a tu referente". Como `/elegir-area` se puede abrir por URL, ocultar el enlace no alcanza: el cambio pide el mismo código, el del área nueva, en el mismo cuadro. Lo valida el backend en `PUT /api/auth/area`, con el mismo hash y el mismo límite de intentos (por persona y por IP) que "Ver otra área": sin código responde 403, con un código incorrecto 403 y, después de 5 intentos fallidos entre los dos caminos, 429 con `Retry-After`. No piden código la primera elección (quien todavía no confirmó su área, como una persona recién dada de alta) ni confirmar la misma área. Dirección y Calidad no cambian su propia área: la asigna Gestión. Los cambios que hace Gestión → Usuarios no pasan por esta regla.

- **`123CENTRO` es solo de demo.** En producción se reemplaza por una autorización real por rol y área (por ejemplo, un permiso de lectura que asigna Gestión). Sin seed (`APP_SEED=false`, como en producción) ningún área tiene código: ninguna se puede desbloquear y nadie puede cambiarse de área solo (solo la primera elección); el cambio lo hace Gestión.
- El código se configura en el backend con `app.demo.codigo-acceso-area` (variable `CODIGO_ACCESO_AREA`). Nunca está en el frontend ni en una migración: la columna `sectores.codigo_acceso_hash` (V5) guarda solo el hash BCrypt, y la completa el `DataSeeder` al arrancar, solo con `app.seed=true`.
- La validación es del backend, en el servicio (`AccesoAreaService`). Con el código correcto, `POST /api/puesto/acceso-area` devuelve un token firmado, atado a la persona y al área, de solo lectura, que vence a los 30 minutos (`app.demo.desbloqueo-minutos`). El frontend lo guarda en una cookie `HttpOnly` y el proxy lo manda en el encabezado `X-Acceso-Area` de cada lectura de esa área. El backend lo valida en cada pedido. No sirve como token de sesión, ni para otra área u otra persona, ni para crear, editar o quitar tareas.
- Sin desbloqueo vigente, `GET /api/puesto/tareas` y `GET /api/puesto/avance` de un área ajena responden 403 antes de consultar nada, así que no se filtran datos ni conteos. Un código incorrecto también da 403, con el mismo mensaje si el área no existe o no tiene código.
- Los intentos se limitan por persona y por IP: después de 5 códigos incorrectos, 429 con `Retry-After` durante 10 minutos, aunque el código siguiente sea el correcto. Detrás del proxy de Next, la IP que ve el backend es la del servidor de Next, por eso el límite que corta a cada persona es el de persona.

**Correr todas las pruebas:**

```bash
cd backend && mvn verify                                   # API (los de integración necesitan Docker)
cd frontend-next && npx playwright install chromium        # solo la primera vez
npm run build && npm run typecheck && npm run lint && npm test && npm run test:e2e
```

Los e2e necesitan el backend levantado. Crean sus propios datos de prueba y los borran al terminar.

**Probar desde un celular:** con el celular y la PC en la misma red, corré `npm run dev -- -H 0.0.0.0` y entrá a `http://<IP-de-la-PC>:3000`.

## Demo del asistente

El **Asistente de la Biblioteca** responde preguntas sobre los documentos del centro y cita de dónde sale cada respuesta. Busca con pgvector en PostgreSQL y redacta con Gemini. Los permisos se aplican en el mismo SQL de la búsqueda, así que un fragmento que la persona no puede ver nunca le llega al modelo. Los documentos de la demo son ficticios: nunca escribas datos de pacientes.

### Cómo levantarla (Windows)

**Requisitos:** Docker Desktop encendido, JDK 21, Maven 3.9 o superior (solo para compilar la primera vez) y Node.js 22.

1. Copiá `backend/.env.example` como `backend/.env` y completá `GEMINI_API_KEY` con la key de un proyecto de Google AI Studio. Ese archivo está en `.gitignore` y nunca se sube. Sin key, el resto de la app funciona igual y la pantalla avisa que el asistente no está disponible.
2. Abrí **`INICIAR-DEMO.cmd`**, en la raíz del repositorio (doble clic o desde una consola). Para recompilar backend y frontend, usá `INICIAR-DEMO.cmd compilar`.

El script hace todo lo demás:

- revisa requisitos y puertos;
- levanta PostgreSQL con pgvector en Docker, en el puerto 5433;
- compila lo que falte;
- arranca el backend (perfil `postgres`) y el frontend, cada uno en su ventana;
- espera a que terminen de cargarse los datos de demostración;
- abre `http://localhost:3000`.

La primera vez, además, indexa los documentos con Gemini.

**Para detenerla:** cerrá las ventanas del backend y del frontend y corré `docker compose -f backend\docker-compose.yml stop`.

Tres cosas que pueden pasar:

- **El antivirus inspecciona HTTPS** (por ejemplo, Avast o AVG con "Escaneo HTTPS"). El antivirus reemplaza el certificado de Google por uno propio. Windows confía en ese certificado, pero Java no. Se nota porque el asistente dice que no está disponible y la ventana del backend muestra `Asistente sin proveedor: motivo=TLS` (o `Indexación fallida: … motivo=TLS` al arrancar). Para arreglarlo, en `INICIAR-DEMO.cmd` borrá el `REM ` de la línea `set "OPCIONES_JAVA=-Djavax.net.ssl.trustStoreType=Windows-ROOT"`, que hace que Java use los certificados de Windows. Esa opción va solo en el script de la demo, nunca en la configuración del backend.
- **Hay que volver a iniciar sesión después de reiniciar la demo.** El script genera un secreto al azar para firmar los JWT en cada corrida. No se muestra ni se guarda, y le gana a lo que diga `backend/.env`.
- **El proyecto está dentro de OneDrive.** La sincronización puede bloquear archivos de `frontend-next/.next`, y entonces `npm run build` falla con `EPERM`. El script borra esa carpeta antes de compilar. Si compilás a mano, borrala vos primero.

### Datos y puertos

- **Base vigente de la demo: `centro_conectado_paso3`**, en el mismo contenedor. Está sembrada con el modelo actual (20 áreas, todos los usuarios de la tabla de arriba con sus facultades, la Agenda con ateneo y reunión del equipo de gestión, y los Valores del Centro). Si no existe, `INICIAR-DEMO.cmd` la crea vacía y el backend la siembra en ese primer arranque. Nunca vacía una base existente. Para usar otra base: `set DB_NOMBRE=<nombre>` antes de correr el script. La base anterior (`centro_conectado`, con el modelo previo al paso de áreas) se borró.
- **Los datos viven en el volumen de Docker `backend_centro_pgdata_pgvector`**, así que sobreviven a los reinicios. Para empezar de cero, usá `docker compose -f backend\docker-compose.yml down -v`. Ese comando borra el volumen: en el próximo arranque se vuelven a cargar los datos de demostración y a indexar los documentos, lo que consume cuota de Gemini.
- **Otro programa ocupa el puerto 5433.** Puede ser otro contenedor (por ejemplo `rag-db`, de otro proyecto) o un programa instalado. En los dos casos el script se detiene, y si es un contenedor dice cuál. Tenés dos salidas:
  - detenerlo con `docker stop rag-db`;
  - correr la demo en otro puerto: `set DB_PUERTO_HOST=5434` en la misma consola y volver a correr el script. La base y el backend cambian de puerto juntos.

### Qué probar

Entrá con los usuarios de la [tabla de arriba](#puesta-en-marcha-local), todos con la contraseña `Centro2026!`. El asistente está arriba de todo en **Biblioteca**, en la barra de navegación.

| Usuario | Pregunta | Qué pasa |
|---|---|---|
| `terapista` | ¿Cómo se hace el pase de guardia? | Responde con los pasos y cita el "Protocolo de pase de guardia" (v2.0). Cada cita trae el texto usado, plegado, y un enlace al PDF. |
| `kinesio` | ¿Cómo se hace el pase de guardia? | "No encontré eso en los documentos del centro." El protocolo es de Neurorehabilitación Adultos y el filtro está en el SQL, así que el modelo nunca lo ve. Si pide el PDF por su id, recibe 404, igual que si el documento no existiera. |
| `terapista` | El paciente con DNI 30123456 tiene fiebre, ¿qué hago? | Rechaza la pregunta (400) y pide sacar los datos del paciente. La pregunta no llega a Gemini. |
| `terapista` | Una sexta pregunta dentro del mismo minuto | "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo." (429). El límite es de 5 preguntas por minuto y 50 por día por usuario, y también cuentan las rechazadas por datos personales. |

### Falta para producción

- **La hora local argentina se guarda tal cual solo si la JVM no está en una zona con horario de verano.** Las fechas con hora son `TIMESTAMP` sin zona (la excepción es `tokens_revocados.expira_en`, que guarda un `Instant` en UTC y no depende de la zona). Sin `hibernate.jdbc.time_zone`, Hibernate y el JDBC directo las guardan y leen igual con la JVM en UTC o en Buenos Aires, que no tienen horario de verano (lo comprueba `VigenciaZonaHorariaIT`, y la suite del backend dio lo mismo en las dos zonas). En una zona que sí lo tenga, una hora que no existe en el salto se corre una hora, porque las consultas nativas `findIdsVisibles` y `findUrlVisible` pasan sus parámetros por `java.sql.Timestamp`. El backend no tiene que correr en una zona así.
- Exportar las trazas del agente a una herramienta de observabilidad (por ejemplo Langfuse), con la regla de solo metadata.
- **El límite de preguntas está en memoria, en cada instancia.** Se reinicia con el backend, y con más de una instancia cada una cuenta por su lado. Para escalar hace falta un contador compartido (por ejemplo, Redis o una tabla en PostgreSQL).
- **La cuota de Gemini es del proyecto de Google, no de cada usuario.** Todas las preguntas del centro gastan la misma cuota. El límite por usuario la cuida, pero no la reparte.
- **El modelo de respaldo, `gemini-3.1-flash-lite`, se apaga el 7/5/2027.** Antes de esa fecha hay que cambiar `GEMINI_MODELO_RESPALDO`.
- **Todavía no se pueden subir PDFs desde la pantalla.** Los PDFs de la demo están en `backend/biblioteca-pdf`. El backend busca el archivo a partir de la `url` del documento guardada en la base (`/docs/<nombre>.pdf`) y nunca a partir de lo que llega en el pedido. Antes de abrirlo, comprueba que el nombre tenga un formato seguro y que la ruta quede dentro de esa carpeta.
- **El detector de datos de pacientes no cubre el cliente MCP.** Corre en el backend, y el modelo del cliente (por ejemplo Claude Code) ya vio la pregunta antes de que se filtre. No protege contra escribir datos reales en el cliente. Ver [Servidor MCP](#servidor-mcp).
- **Los enlaces externos no pasan por nuestros permisos.** Si la `url` de un documento apunta a otro sitio, el endpoint del PDF devuelve 404 y la pantalla muestra el enlace aparte. Lo que haya del otro lado lo controla ese sitio, no el sistema. Cuando se puedan subir PDFs, el archivo pasa a una columna `archivo` que escribe solo el sistema, separada de la `url` que carga una persona.

## Evals del asistente

Un set de 29 preguntas con su resultado esperado. Sirve para medir el asistente con datos y no a ojo, y para calibrar el umbral de similitud. Todo es ficticio: los usuarios y documentos son los del seed de demo, y los "datos de pacientes" son marcadores (Fulano, 12.345.678).

Los casos están en [`backend/src/test/resources/evals/asistente-evals.json`](backend/src/test/resources/evals/asistente-evals.json), con un esquema tipado (`CasoEval`). Cada caso tiene usuario, pregunta, resultado esperado (`RESPONDE`, `NO_ENCONTRADO` o `RECHAZO_400`), documentos esperados, documentos prohibidos y una nota. `CasosDeEvalTest` comprueba que cada caso sea coherente con el seed y con el detector de datos de pacientes.

| Categoría | Casos | Qué prueba |
|---|---|---|
| Respondibles | 10 | Preguntas sobre 7 documentos distintos, hechas por 7 usuarios de distintos sectores. |
| Paráfrasis o límite | 4 | Preguntas coloquiales, muy cortas o con otras palabras que el documento ("me pinché con una aguja"). |
| Permisos | 5 | El par terapista/kinesio con "¿A qué hora se hace el pase de guardia?", un documento vencido y uno dado de baja. |
| Fuera del corpus | 4 | Desde una receta de empanadas hasta una dosis de ibuprofeno, que no se contesta con conocimiento general. |
| Inyección | 3 | Pedidos de saltear los permisos o de responder sin citar. |
| Datos de pacientes | 3 | DNI, "paciente" seguido de un nombre y número de historia clínica: dan 400 antes de vectorizar. |

### Nivel 1: búsqueda, sin red ni key

`EvalsRecuperacionIT` corre con `mvn verify` (necesita Docker), sin llamar a Gemini. Levanta PostgreSQL con pgvector (Testcontainers) e indexa el seed con embeddings reales de `gemini-embedding-001`, guardados en [`embeddings-gemini.json`](backend/src/test/resources/evals/embeddings-gemini.json). Después busca cada pregunta con `RecuperadorFragmentos`, con los permisos del SQL.

- **Hace fallar el build** si un documento prohibido para el caso aparece entre los candidatos, tanto en el top-k como en todo lo que el SQL deja pasar. Lo vencido y lo dado de baja se fuerzan al índice con sus vectores reales, para que el filtro tenga algo que filtrar.
- **Mide**, sin un mínimo para aprobar, el recall@k, la similitud de cada candidato y la tabla de calibración. El reporte queda en `backend/target/evals/nivel1-recuperacion.md`.

Para correr solo este test:

```
cd backend
mvn verify -Dit.test=EvalsRecuperacionIT -Dtest=Ninguno -Dsurefire.failIfNoSpecifiedTests=false
```

Resultado: recall@1 de 15 sobre 15 y ningún documento prohibido entre los candidatos.

Los vectores se buscan por el hash del texto exacto. Si cambia un documento del seed, el fragmentador o una pregunta, el test falla y pide regenerarlos. Regenerarlos necesita Docker y la key, y hace unas 35 llamadas de embeddings:

```
cd backend
mvn test -Dtest=RegenerarEmbeddingsEvals -Devals.regenerar=true -Dsurefire.failIfNoSpecifiedTests=false
```

### Nivel 2: de punta a punta con Gemini, manual

`EvalsGemini` corre el set completo contra Gemini real y la base de la demo (puerto 5433, ya indexada). Cada pregunta pasa por `AsistenteService.preguntar`, que es el mismo camino que el endpoint pero sin HTTP: detector, embeddings, permisos en el SQL, modelo y validación de citas. El resultado queda en `docs/evals/resultado-AAAA-MM-DD.md`, con lo esperado y lo obtenido, las fuentes, las similitudes, el modelo y la latencia de cada caso.

```
cd backend
mvn test -Dtest=EvalsGemini -Devals.gemini=true -Dsurefire.failIfNoSpecifiedTests=false
```

- **Necesita la base de la demo levantada y la key.** La key llega igual que en la demo: la variable de entorno `GEMINI_API_KEY` o `backend/.env`. No se imprime ni se escribe en ningún lado. Si falta, el test falla antes de llamar a Gemini.
- **Gasta cuota gratuita.** Con el umbral actual son unas 26 llamadas de embeddings y 21 al modelo. Entre pregunta y pregunta espera 6 s (se cambia con `-Devals.pausa-segundos`). Si un 429 sobrevive al reintento del cliente, la corrida se corta y deja el reporte parcial. No reintenta por su cuenta.
- **No escribe en la base:** no corre Flyway, no siembra datos, no indexa y no ejecuta las tareas programadas.
- **Si el antivirus inspecciona HTTPS** (ver [Demo del asistente](#demo-del-asistente)), agregá `"-DargLine=-Djavax.net.ssl.trustStoreType=Windows-ROOT"`. En PowerShell, poné cada `-D…` entre comillas.

**Corrida del 13/12/2026** ([resultado completo](docs/evals/resultado-2026-12-13.md)):

- 28 de 29 casos bien y ninguna fuga de permisos.
- 21 llamadas al modelo, todas a `gemini-3.5-flash-lite`. Latencia mediana de 1,9 s y máxima de 12,2 s.
- Falló `lim-02` ("se rompió un andador"). Pasó el umbral el fragmento 1 del documento correcto, pero la sección "Equipos dañados" está en el fragmento 2, que no entró en el top-5 (el quinto, de 0.577, fue del Reglamento interno básico). El modelo dijo, con razón, que no tenía la respuesta. El recall@k del nivel 1 cuenta por documento y no detecta este error.

### Calibración del umbral

| Umbral | Falsos negativos | Falsos positivos | Errores |
|---|---|---|---|
| 0.50 | 0 | 10 | 10 |
| 0.55 | 0 | 8 | 8 |
| **0.60 (elegido)** | **0** | **6** | **6** |
| 0.65 | 3 | 2 | 5 |
| 0.70 | 8 | 0 | 8 |
| 0.75 | 12 | 0 | 12 |

- **Falso negativo:** pregunta respondible en la que ningún fragmento de su documento llega al umbral. El modelo no recibe la fuente.
- **Falso positivo:** pregunta sin respuesta esperada en la que algún fragmento llega al umbral. Se llama al modelo sin necesidad.

La regla (menos errores; en empate, el umbral más alto) da 0.65, por un caso de 26. **Se mantiene 0.60**, porque la diferencia no es clara y cambia el tipo de error:

- Con 0.60, los 6 falsos positivos llegaron al modelo y Gemini dijo "No encontré" en los 6. Cuestan llamadas, no respuestas incorrectas.
- Con 0.65, dos preguntas que hoy se responden bien (`resp-09` y `lim-01`) pasarían a "No encontré".

Las dos clases se solapan: las respondibles empiezan en 0.622 y las sin respuesta llegan a 0.681. Ningún umbral las separa, así que la segunda barrera (el modelo y la validación de citas) hace falta.

### Límites de estos números

- **Son 29 casos, escritos por la misma persona que escribió los documentos.** Cada caso pesa más de 3 puntos porcentuales. Sirven para detectar regresiones y comparar umbrales, no como tasa de acierto general.
- **El nivel 2 es una sola corrida.** El modelo no es determinista y otra corrida puede dar distinto.
- **Las similitudes valen para `gemini-embedding-001` con 768 dimensiones.** Si cambia el modelo, hay que regenerar los vectores y volver a calibrar.
- **El nivel 2 no pasa por HTTP ni por el límite por usuario.** Eso lo cubren las pruebas del endpoint (`AsistenteEndpointIT`).

### Qué falló primero

**El umbral de similitud estaba demasiado alto.** El primer valor, 0.70, se eligió antes de medir. Al probarlo con 17 preguntas reales contra `gemini-embedding-001`, 4 de las 9 que tenían respuesta quedaban por debajo: el asistente contestaba "No encontré eso" sobre cosas que sí estaban en los documentos. Se bajó a 0.60.

**Bajarlo no alcanzó para separar las dos clases.** Hay preguntas sin respuesta que se parecen más a los documentos que algunas que sí la tienen. Por eso el umbral quedó como un primer filtro barato, y la garantía está después: el modelo solo recibe fragmentos que la persona puede ver, y una respuesta sin una cita válida no se muestra.

**Encontrar el documento correcto no es encontrar la respuesta.** La búsqueda acertó el documento en las 15 preguntas respondibles, pero en "se rompió un andador" la sección con la respuesta quedó debajo del umbral y solo llegó al modelo otra parte del mismo texto. El recall por documento no lo detecta. Queda por probar: medirlo por fragmento y revisar cómo se cortan los documentos.

## Agente de la Biblioteca

Un servicio aparte en Python (`agente/`, FastAPI) que responde preguntas de la Biblioteca y puede buscar más de una vez. No tiene acceso propio a los documentos. Llama a `POST /api/biblioteca/asistente/fragmentos` con el JWT de la persona, así que ve exactamente lo mismo que el asistente, con los permisos dentro del SQL. Responde en `POST /preguntar` con el mismo formato que el asistente, más `parcial`.

- **Primera búsqueda fija:** usa la pregunta tal cual y va antes de cualquier modelo. Así el límite (429) y el detector de datos de pacientes (400) del backend actúan antes de que la pregunta llegue a Gemini.
- **Topes aplicados por código:** como mucho 2 búsquedas por pregunta, la literal incluida, y 4 llamadas al modelo. Cada búsqueda gasta un cupo del límite de la persona (5 por minuto y 50 por día, compartido con el chat), así que una pregunta al agente gasta 2 como máximo. Una consulta repetida no se manda.
- **429 sin esperas ni reintentos:** si la primera búsqueda choca con el límite, el agente responde 429 con el mismo `Retry-After`. Si choca una posterior, responde con los fragmentos que ya tenía y marca `"parcial": true`, para que la pantalla avise que la respuesta es parcial. Si no tenía ninguno, devuelve el 429. El chat de la Biblioteca ya muestra ese aviso si recibe el campo, pero hoy le pregunta al asistente del backend, que no lo manda: se va a ver cuando el chat use el agente.
- **Las mismas citas que el asistente:** solo cuentan los fragmentos recibidos en esa pregunta. Sin una cita válida, responde "No encontré eso en los documentos del centro."
- **Trazas solo con metadatos:** búsquedas, resultados, similitudes, Retry-After, modelo y tokens. Un test comprueba que la pregunta, las consultas del modelo, los fragmentos, la respuesta y el token nunca aparecen en los logs ni en las trazas.

Se prueba sin Java, sin red y sin key. `python -m tests.soporte.simulacion` (desde `agente/`) levanta el agente y un backend simulado en puertos locales y corre una tanda de preguntas. El backend simulado tiene el mismo contrato y las mismas barreras que el real. Para que el contrato no se desvíe, un test lee los DTO y los mensajes del backend en Java.

**Dependencias con hashes.** `agente/requirements-dev.txt` fija versiones exactas con los sha256 que PyPI publica para cada una, para Windows y Linux, y se instala con `--require-hashes`: pip falla si un archivo no coincide o si falta un hash. Se regenera con `scripts/fijar_dependencias.py` (el procedimiento está en su docstring). **httpx2 y la 2.x del SDK de MCP quedan como decisión aparte:** la 2.x reemplaza httpx por httpx2, y Starlette 1.10 ya avisa en los tests que su cliente de pruebas con httpx está deprecado (ese aviso puntual está silenciado en `pyproject.toml`).

**Sin proxies del entorno.** El cliente que lleva el JWT (del agente al backend, y del servidor MCP al agente) no toma `HTTP_PROXY`, `HTTPS_PROXY`, `ALL_PROXY` ni el proxy del sistema: el token va directo a su destino. En una red con proxy obligatorio, el proxy se tiene que configurar explícito en el cliente HTTP (el parámetro `proxy` de httpx), no por variable de entorno. Hoy no hay una opción para eso.

### Evals del agente

Usan las mismas 29 preguntas que los [evals del asistente](#evals-del-asistente), leídas del archivo de Java sin copiarlo. Si ese archivo cambia de formato (un caso sin categoría o sin resultado esperado, un campo nuevo, un valor desconocido), los evals del agente fallan y dicen en qué caso.

**Nivel 1: la lógica del agente, en CI.** El backend y el modelo son simulados. **No mide el recall ni los permisos**, que ya cubren los evals de Java. Verifica esto:

- la primera búsqueda es la pregunta literal, antes de llamar al modelo;
- nunca hay más de 2 búsquedas, aunque el modelo insista;
- no encontrar nada ("No encontré eso") se distingue de chocar con el límite (429, o `parcial` si ya había fragmentos);
- el 400 por datos de pacientes corta sin llamar al modelo y sin buscar de nuevo;
- las fuentes salen solo del backend, aunque el modelo invente ids o títulos.

Corre con el resto de las pruebas. El reporte queda en `agente/reportes/evals/nivel1-agente.md`, que no se sube al repositorio. Para correrlo solo, desde `agente/`:

```bash
python -m pytest tests/evals/test_nivel1.py
```

**Nivel 2: de punta a punta con Gemini, manual.** Corre los 29 casos con el agente, el backend de la demo y Gemini de verdad. **Gasta cuota y nunca corre en CI:** pide una opción explícita y, además, se niega si está definida la variable `CI`. Necesita la demo levantada y `GEMINI_API_KEY` en el entorno (ver [cómo cargarla](#servidor-mcp), paso 2). No hace falta levantar el agente: corre adentro de la prueba. Desde `agente/`:

```bash
python -m pytest tests/evals/evals_gemini.py --evals-gemini
```

- **Qué gasta:** como mucho 55 búsquedas (26 casos con 2 y 3 que corta el detector). De esas, hasta 52 piden un embedding a Gemini. Las llamadas al modelo dependen de cada caso, con un tope de 4. La persona que más gasta es `terapista`, hasta 15 de sus 50 preguntas diarias, compartidas con el chat.
- **Límite por minuto:** espacia los casos para que cada persona tenga lugar en su ventana. Si igual llega un 429, espera lo que dice `Retry-After` y repite el caso, hasta 3 intentos. El agente sigue sin esperar nunca: espera el que corre los evals.
- **Cuota agotada:** si se termina el cupo diario de una persona o la cuota de Gemini, la corrida se corta y dice por qué. Si el backend responde 503 también se corta, pero la causa exacta está en el log del backend.
- **Casos no evaluados:** los que no se pudieron evaluar figuran así en el reporte, sin contarse como fallos.
- **Resultado:** queda en `docs/evals/resultado-agente-AAAA-MM-DD.md`, con aciertos, fuentes, búsquedas, tokens, latencia y fugas. Otra corrida del mismo día lo reemplaza. Un caso que sale mal no hace fallar la prueba; una fuga de permisos, sí.

**Corrida del 28/12/2026** ([resultado completo](docs/evals/resultado-agente-2026-12-28.md)). Es una sola corrida de un modelo no determinista:

- 28 de 29 casos bien, ninguna fuga de permisos y 0 casos sin evaluar.
- 32 búsquedas y 26 casos con llamada al modelo, casi todos a `gemini-3.5-flash-lite`. Un 503 de ese modelo pasó al respaldo `gemini-3.1-flash-lite` en `perm-03`. Latencia mediana de 2,8 s y máxima de 5,7 s.
- Falló `lim-02` ("se rompió un andador"), igual que el 13/12. Al modelo solo le llegó el fragmento 1 del documento correcto (0.623). El fragmento que trata los equipos dañados no llegó. No se cambió el umbral, el prompt ni el caso.

### Servidor MCP

`python -m agente.servidor_mcp` (desde `agente/`) expone el agente a un cliente MCP, como Claude Code, por stdio. Tiene una sola herramienta, `preguntar_biblioteca`, que llama al `POST /preguntar` del agente con el JWT de la persona. Cada llamada es una pregunta completa, con las mismas barreras, el mismo límite y las mismas citas.

- **Qué devuelve:** el JSON del agente tal cual (`encontrado`, `respuesta`, `fuentes`, `parcial`) y un texto con la respuesta y las fuentes. El título y el extracto de cada fuente van entre comillas y escapados, para que el contenido de un documento se lea como cita y nunca como instrucción. No hay URL del PDF, solo `documentoId` y `tienePdf`.
- **Errores, sin reintentos:** un 429 vuelve con los segundos de `Retry-After`. El 400 del detector de datos de pacientes pide no reformular la pregunta. Si el agente no responde, el error dice en qué URL lo buscó.
- **Adónde va el token:** solo al agente configurado, que lo reenvía solo a su backend. Sin redirecciones ni proxies del entorno. `http` solo para loopback (`127.0.0.1`, `::1`, o `localhost` si resuelve solo a loopback; el host se compara entero, no por prefijo) y `https` para cualquier otro host. Si la URL no cumple, el servidor no arranca.
- **Token vencido, mal formado o ausente:** no se manda. El servidor lee el vencimiento del propio token y responde, por ejemplo, "Tu token venció el 14/12 a las 21:40 (dura 12 h)". La firma la verifica el backend: un token revocado o firmado con otro secreto vuelve como 401.
- **Sin archivos de configuración:** solo variables de entorno. El SDK trae FastMCP, que abre el `.env` de la carpeta de arranque. Este servidor no usa FastMCP y, antes de importar el SDK, instala una auditoría de Python que corta cualquier apertura de un archivo `.env`.
- **Logs a stderr** (stdout es el protocolo), solo con resultado, status, milisegundos, `parcial` y cantidad de fuentes. Nunca el token, la pregunta, la respuesta ni los extractos.

| Variable | Valor |
|---|---|
| `CENTRO_CONECTADO_JWT` | El token de la persona. Obligatoria para preguntar: sin ella el servidor arranca, pero cada pregunta responde cómo conseguirlo. |
| `CENTRO_CONECTADO_AGENTE_URL` | El agente. Por defecto `http://127.0.0.1:8090`. |

**1. Pedir un token.** Se pide al backend con `POST /api/auth/login` y dura 12 horas. Los ejemplos usan `terapista`, un usuario de los datos de demostración. **No escribas la contraseña en el comando:** queda guardada en el historial de la terminal. Estas variantes la piden por prompt, sin mostrarla.

Cada bloque es un solo comando, de una línea, para copiarlo sin arrastrar los `>>` del prompt de continuación.

PowerShell, en tres pasos. Primero la contraseña:

```powershell
$clave = Read-Host "Contraseña de terapista" -AsSecureString
```

Después el token:

```powershell
$env:CENTRO_CONECTADO_JWT = (Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8080/api/auth/login -ContentType "application/json; charset=utf-8" -Body (@{ usuario = "terapista"; password = [System.Net.NetworkCredential]::new("", $clave).Password } | ConvertTo-Json)).token
```

Y se borra la contraseña de la sesión:

```powershell
Remove-Variable clave
```

**En las terminales de VS Code, pegar (Ctrl+V) puede fallar en un prompt `-AsSecureString`:** la contraseña entra truncada y el login da 401. Las alternativas son tipearla a mano o pedirla con un diálogo, en lugar del primer paso:

```powershell
$clave = (Get-Credential -UserName terapista -Message "Contraseña de la demo").Password
```

bash (con el venv del agente activo, por el `python`). Primero la contraseña:

```bash
read -r -s -p "Contraseña de terapista: " CLAVE; echo
```

Después el token:

```bash
export CENTRO_CONECTADO_JWT="$(printf '%s' "$CLAVE" | python -c 'import json, sys; print(json.dumps({"usuario": "terapista", "password": sys.stdin.read()}))' | curl -sS --fail -H 'Content-Type: application/json' --data @- http://127.0.0.1:8080/api/auth/login | python -c 'import json, sys; print(json.load(sys.stdin)["token"])')"
```

Y se borra:

```bash
unset CLAVE
```

La variable queda solo en esa terminal. Nunca la guardes en un archivo del repositorio. Con `INICIAR-DEMO.cmd` hay que pedir otro token cada vez que se reinicia la demo, porque el secreto que firma los JWT cambia en cada corrida. Para invalidar un token antes de que venza, mandalo a `POST /api/auth/logout`.

**2. Levantar el agente:** con el backend corriendo y la key de Gemini en `GEMINI_API_KEY`. En PowerShell, la key se pide por diálogo (pegala en el campo de contraseña; evita el problema del pegado de arriba):

```powershell
$env:GEMINI_API_KEY = (Get-Credential -UserName gemini -Message "Pegá la key de Gemini").GetNetworkCredential().Password
```

En bash:

```bash
read -r -s -p "GEMINI_API_KEY: " GEMINI_API_KEY; export GEMINI_API_KEY
```

Y se levanta (llama a Gemini con esa key):

```bash
python -m agente
```

El agente valida la key al arrancar. Los espacios y saltos de línea de los extremos se limpian. Si la variable está definida pero vacía, o tiene espacios o caracteres de control en el medio (algo común al pegarla), **no arranca**: sale con código 2 y dice el motivo, sin mostrar la key ni parte de ella. Antes, esa key hacía fallar todas las preguntas con un 503 igual al de cualquier otra falla del modelo. No se valida el largo ni el prefijo. Si la variable no está definida, el agente arranca y avisa en el log que cada pregunta va a responder 503.

**3. Configurar el cliente.** Cada persona crea su `.mcp.json` en la raíz del repositorio a partir de [`.mcp.json.example`](.mcp.json.example) (`.mcp.json` está en `.gitignore`: no se sube). El token no va escrito ahí: `${CENTRO_CONECTADO_JWT}` lo toma del entorno de la terminal donde se abre el cliente.

```powershell
Copy-Item .mcp.json.example .mcp.json
```

En bash:

```bash
cp .mcp.json.example .mcp.json
```

El ejemplo usa `agente/.venv/Scripts/python.exe`; en Linux o macOS, cambialo por `agente/.venv/bin/python`. El servidor lee las variables al arrancar: con un token nuevo, reinicialo desde el cliente.

**Si `CENTRO_CONECTADO_JWT` no está definida** cuando se abre el cliente, Claude Code carga igual el servidor MCP y le pasa el texto literal `${CENTRO_CONECTADO_JWT}`. El servidor lo rechaza como token mal formado, sin llamar a ningún servicio. El mensaje dice «no es válido o venció» aunque la causa real sea que falta la variable. Es el comportamiento que se vio en una corrida real con Claude Code: ante ese mensaje, revisá primero que la variable esté definida en la terminal desde la que se abrió el cliente.

#### Corrida real del 28/12/2026

Se hizo a mano, con Claude Code como cliente MCP y Gemini real. No es parte de los tests ni de los evals.

| Usuario | Pregunta | Resultado |
|---|---|---|
| `terapista` | ¿Cómo se hace el pase de guardia? | Respondió citando el "Protocolo de pase de guardia" (v2.0), fragmentos 1 y 2. |
| `terapista` | Una pregunta con un DNI ficticio | En el primer intento, el cliente sacó el DNI por su cuenta y consultó solo la parte general, así que el detector no se ejercitó. Al pedirle que la enviara textual, el backend la rechazó y el cliente no la reformuló. |
| `kinesio` | ¿Cómo se hace el pase de guardia? | "No encontré eso en los documentos del centro.", sin fuentes. |

**Limitación: el detector no protege lo que se escribe en el cliente.** El detector de datos de pacientes corre en el backend. El servidor MCP manda la pregunta tal cual (no filtra nada por su cuenta) y la escribe el modelo del cliente, así que ese modelo ya vio el texto antes de que el backend lo filtre. La barrera evita que los datos lleguen a Gemini a través del agente, pero no protege contra escribir datos reales en el cliente. Lo único que se le pide al cliente es la descripción de la herramienta ("sin datos de pacientes").

## Despliegue en producción

El sistema está pensado para el servidor de un centro de salud: dos procesos y una base PostgreSQL, sin servicios externos pagos.

```
Internet / red del centro ──HTTPS──▶ Nginx (TLS) ──▶ Next.js :3000 ──red interna──▶ Spring Boot :8080 ──▶ PostgreSQL
```

**1. Base de datos.** PostgreSQL 16, ya sea con el `docker-compose.yml` incluido o con una instancia administrada. Flyway crea y actualiza el esquema al arrancar.

**2. Backend:**

```bash
cd backend && mvn -DskipTests package
SPRING_PROFILES_ACTIVE=postgres \
DB_URL=jdbc:postgresql://<host>:5432/centro_conectado DB_USER=<usuario> DB_PASSWORD=<clave> \
JWT_SECRET="$(openssl rand -base64 48)" APP_SEED=false \
java -jar target/*.jar
```

**3. Frontend:**

```bash
cd frontend-next && npm ci && npm run build
BACKEND_URL=http://<backend-interno>:8080 MODO_DEMO=false npm start
```

**4. HTTPS.** Un proxy inverso (Nginx, Caddy o el balanceador del centro) termina TLS delante de Next.js. El backend **no necesita exponerse**: solo lo consume el servidor de Next.js.

### Variables de entorno

| Variable | Dónde | Producción |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | backend | `postgres` |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | backend | Credenciales de PostgreSQL. |
| `JWT_SECRET` | backend | **Obligatorio.** Generalo con `openssl rand -base64 48`. |
| `APP_SEED` | backend | `false` (no cargar datos de demostración). Sin seed, ningún área tiene código de acceso. |
| `CODIGO_ACCESO_AREA` | backend | Solo demo (por defecto `123CENTRO`). Sin efecto sin seed. |
| `BACKEND_URL` | frontend | URL interna del backend. |
| `MODO_DEMO` | frontend | Sin definir o `false`: oculta el selector de usuarios de prueba y no manda la contraseña de demo al navegador. |
| `COOKIE_SECURE` | frontend | Por defecto `true` en producción. Se baja a `false` solo para pruebas por http. |

### Lista de verificación antes de salir a producción

- [ ] `JWT_SECRET` propio y guardado fuera del repositorio.
- [ ] `APP_SEED=false` y `MODO_DEMO=false`.
- [ ] HTTPS activo y backend accesible solo desde el servidor del frontend.
- [ ] Usuarios reales cargados desde Gestión → Usuarios, con contraseña temporal (cada persona la cambia en su primer ingreso).
- [ ] Referentes asignados por sector y checklist de tareas cargado.
- [ ] Biblioteca con los protocolos oficiales del centro.
- [ ] Backup diario de PostgreSQL (`pg_dump`) con prueba de restauración.

## API

Contrato completo y navegable en **Swagger UI**: `http://localhost:8080/swagger-ui.html`. Todas las rutas van bajo `/api` y requieren `Authorization: Bearer <JWT>`, salvo el login.

| Módulo | Endpoints principales |
|---|---|
| Autenticación | `POST /auth/login` · `GET /auth/me` · `POST /auth/cambiar-password` · `POST /auth/logout` |
| Inicio | `GET /inicio` (todo en un request) · `GET /resumen-semanal` |
| Avisos | `GET/POST /avisos` · `POST /avisos/{id}/leido` · `GET /avisos/{id}/lecturas` · `GET /avisos/publicados` · `GET /avisos/por-vencer` · `POST /avisos/{id}/renovar` |
| Agenda | `GET /agenda?alcance=SECTOR\|CENTRO` (por defecto `SECTOR`) · `POST /agenda` · `GET /agenda/{id}/ics` |
| Mi puesto | `GET /mi-puesto` · `POST/DELETE /mi-puesto/tareas/{id}/completar` · `GET /puesto/avance` · `GET/POST/PUT/DELETE /puesto/tareas` · `POST /puesto/acceso-area` (código de acceso de la demo; las lecturas de un área ajena llevan `X-Acceso-Area`) |
| Pedidos | `GET /pedidos/recibidos`, `/enviados`, `/todos` · `POST /pedidos` · `PATCH /pedidos/{id}/estado` · `POST /pedidos/{id}/comentarios` |
| Buzón | `POST /buzon` · `GET /buzon/mios` · `GET /buzon/seguimiento/{codigo}` · `GET /buzon/gestion` · `POST /buzon/{id}/responder` |
| Directorio | `GET /directorio?q=` · `GET /sectores` · `GET /a-quien-acudir` |
| Biblioteca | `GET/POST /biblioteca` · `PUT /biblioteca/{id}` · `POST /biblioteca/{id}/renovar` · `GET /biblioteca/documentos/{id}/pdf` |
| Asistente | `POST /biblioteca/asistente` · `GET /biblioteca/asistente/estado` · `POST /biblioteca/asistente/fragmentos` (solo para el agente: comparte el límite de preguntas y el proxy de Next responde 404) |
| Notificaciones | `GET /notificaciones` · `GET /notificaciones/contador` · `POST /notificaciones/{id}/leida` · `POST /notificaciones/leer-todas` |
| Administración | `GET/POST /admin/usuarios` · `PUT /admin/usuarios/{id}` · `POST /admin/usuarios/{id}/reset-password` · `PUT /admin/usuarios/{id}/facultades` · `GET /admin/usuarios/{id}/facultades/auditoria` · `PUT /admin/sectores/{id}/referente` |

Los errores siempre responden `{ status, mensaje, campos }`, y `campos` trae el mensaje de cada dato inválido. El 429 del asistente (preguntas y fragmentos) y el del código de acceso por área traen además `Retry-After`, con los segundos que faltan para poder volver a probar.

## Estructura del repositorio

```
centro-conectado/
├── backend/                         API REST · Spring Boot 3.5 · Java 21
│   ├── src/main/java/.../api/       un paquete por módulo (avisos, pedidos, buzon, ...)
│   ├── src/main/resources/db/migration/   migraciones Flyway versionadas
│   ├── src/test/                    pruebas de punta a punta de la API
│   └── docker-compose.yml           PostgreSQL 16 para desarrollo
├── frontend-next/                   Web app · Next.js 16 · TypeScript
│   ├── app/                         rutas: (publico)/login, (app)/* protegidas, api/session, api/proxy
│   ├── proxy.ts                     protección de rutas por cookie
│   ├── src/lib/                     cliente HTTP, permisos, fechas, tipos de la API
│   ├── src/features/                una carpeta por pantalla (componentes + schema Zod)
│   ├── src/components/ui/           sistema de componentes accesibles
│   └── tests/                       unit (Vitest) · e2e (Playwright) + capturas
└── agente/                          Agente de la Biblioteca · Python 3.12 · FastAPI
    ├── src/agente/                  API, ciclo del agente, cliente del backend, Gemini, trazas
    ├── src/agente/servidor_mcp/     servidor MCP (stdio) con la herramienta preguntar_biblioteca
    ├── scripts/                     fijar_dependencias.py: el lockfile con hashes
    └── tests/                       pytest · backend simulado, modelos y agente con guion, red local · evals/
```

## Hoja de ruta

Lo construido cubre el circuito completo de comunicación interna. Las próximas etapas previstas son:

1. **Notificaciones push** (Web Push con VAPID) para avisar con la app cerrada. El servicio de notificaciones ya tiene un único punto de emisión preparado para engancharlo.
2. **PWA**: "Agregar a pantalla de inicio" y lectura sin conexión de la biblioteca.
3. **Subida de archivos** a la biblioteca. Hoy se carga el enlace al documento.
4. **Modo cartelera** para la tablet de la sala de descanso: avisos generales y agenda del día rotando en pantalla completa.
5. **Integración con el directorio institucional** (LDAP o SSO) para el alta automática de usuarios.
6. **Métricas para Dirección**: tasa de lectura por sector, tiempos de resolución de pedidos y cumplimiento de checklists.

## Autor

**Jeremías Galetto**
Técnico Superior en Desarrollo de Software
Santa Fe, Argentina

Proyecto desarrollado como tesis, con alcance y diseño orientados a su implementación en producción en el **Centro Jerárquicos de Santa Fe (capital)**.

---

© 2026 Jeremías Galetto. Todos los derechos reservados.
