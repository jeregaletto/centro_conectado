# CLAUDE.md

Centro Conectado: comunicación interna por roles para un centro de salud, con un asistente RAG sobre la
Biblioteca. El código, los comentarios y los textos están en español. Más contexto en `README.md`.

## Stack

- **Backend** (`backend/`): Java 21, Spring Boot 3.5 (web, data-jpa, security, validation, actuator), Maven.
  JWT con jjwt, springdoc, Flyway, Testcontainers.
- **Base**: PostgreSQL 16 + pgvector. H2 en los perfiles `dev` y `test`.
- **Frontend** (`frontend-next/`): Node 22, Next.js 16 (App Router, Cache Components), React 19,
  TypeScript strict, Tailwind, Zod, Zustand, ESLint, Vitest, Playwright.
- **Agente** (`agente/`): Python 3.12, FastAPI, httpx, pytest. Busca en el backend y redacta con Gemini. Incluye
  un servidor MCP (SDK `mcp` 1.x; la 2.x, que pasa a httpx2, es una decisión aparte).
- **IA**: Gemini por HTTP, sin SDK (backend y agente). Modelos y parámetros en `application.yml` (`app.asistente`)
  y en las variables de entorno del agente (`agente/src/agente/config.py`).
- Versiones exactas: ver `backend/pom.xml`, `frontend-next/package.json` y `agente/requirements-dev.txt`. No las
  copies acá: se desactualizan.
- Next 16 cambia APIs: leé `frontend-next/AGENTS.md` antes de escribir código de Next.

## Comandos

### Backend (desde `backend/`)

```bash
mvn spring-boot:run              # perfil dev (H2 + seed), http://localhost:8080
mvn -DskipTests package          # build del jar
mvn test                         # tests unitarios (*Test), sin Docker
mvn test -Dtest=FragmentadorTest # un solo test
mvn verify                       # unitarios + ITs (*IT, necesitan Docker) + evals nivel 1

# Evals nivel 1 solo (búsqueda, sin red ni key, necesita Docker). Reporte: target/evals/nivel1-recuperacion.md
mvn verify -Dit.test=EvalsRecuperacionIT -Dtest=Ninguno -Dsurefire.failIfNoSpecifiedTests=false

# Evals nivel 2 (Gemini real + base de la demo en 5433). MANUAL y GASTA CUOTA.
mvn test -Dtest=EvalsGemini -Devals.gemini=true -Dsurefire.failIfNoSpecifiedTests=false

# Regenerar embeddings de los evals (Docker + key). También GASTA CUOTA.
mvn test -Dtest=RegenerarEmbeddingsEvals -Devals.regenerar=true -Dsurefire.failIfNoSpecifiedTests=false
```

**Nunca corras el nivel 2 ni la regeneración de embeddings si el usuario no lo pide.**

### Frontend (desde `frontend-next/`)

```bash
npm ci             # instalar según el lockfile
npm run dev        # http://localhost:3000
npm run build      # next build
npm run start      # servir el build
npm run typecheck  # next typegen && tsc --noEmit
npm run lint       # eslint
npm test           # vitest run (tests/unit)
npm run test:watch # vitest en modo watch
npm run test:e2e   # playwright (necesita el backend levantado)
```

### Agente (desde `agente/`, con un venv en `agente/.venv`)

```bash
python -m pip install --require-hashes -r requirements-dev.txt
python -m pip install --no-deps --no-build-isolation -e .
python -m pytest                       # todo con backend y modelo simulados: sin Java, red ni key
python -m pytest tests/test_agente.py  # un archivo
python -m tests.soporte.simulacion     # agente + backend simulado en puertos locales (18090 y 18080)
python -m agente                       # el agente real, http://127.0.0.1:8090 (usa GEMINI_API_KEY)
python -m agente.servidor_mcp          # servidor MCP por stdio (usa CENTRO_CONECTADO_JWT)
```

`python -m agente` llama a Gemini con la key del entorno: no lo corras sin pedido. `CENTRO_CONECTADO_JWT` es una
credencial: nunca la leas, muestres ni pidas. Si `GEMINI_API_KEY` está definida pero vacía o con espacios o
caracteres de control en el medio, el agente no arranca (código 2) y el mensaje nunca lleva el valor; sin definir,
arranca y responde 503.

`requirements-dev.txt` es un lockfile con los sha256 de PyPI: no se edita a mano, se regenera con
`scripts/fijar_dependencias.py` (ver su docstring). Nunca `--trusted-host`, nunca sin `--require-hashes`.

### Demo (Windows)

`INICIAR-DEMO.cmd` (raíz) levanta base, backend y frontend. Usa `backend/.env` y Gemini: no lo corras sin pedido.

## CI

`.github/workflows/ci.yml`: CI corre `mvn -B verify`, el frontend sin Playwright (typecheck, lint, test,
build) y `pytest` del agente; el nivel 2 nunca corre en CI. Ningún paso de CI usa la key de Gemini.

El job de backend fija `TZ=America/Argentina/Buenos_Aires`: es un paliativo del desfase entre Hibernate y el
JDBC directo (con la JVM en UTC, el listado y el asistente difieren 3 h en la vigencia). No lo saques hasta
arreglar la persistencia, fase obligatoria antes del deploy (fase 6). Hasta entonces, todo deploy del backend
fija la misma `TZ`.

## Estructura

### Backend: un paquete por módulo en `backend/src/main/java/com/centroconectado/api/`

- Módulos: `usuarios`, `avisos`, `agenda`, `notificaciones`, `puesto`, `pedidos`, `buzon`, `biblioteca`,
  `inicio`, `jobs`.
- Transversales: `common` (excepciones, vigencia), `config`, `security` (JWT y revocación), `ia`, `seed`.
- Dentro de un módulo: entidad JPA, `XRepository`, `XService`, `XController` y `dto/` con `record`
  (`XDto` de salida, `XRequest` de entrada).
- Migraciones: `src/main/resources/db/migration/` (V1, V2) y `db/vendor/{h2,postgresql}/` (V3).
- Tests en `src/test/java/...`: `*Test` (surefire), `*IT` (failsafe), dobles en `soporte/`.

### Frontend: una carpeta por feature en `frontend-next/src/features/<feature>/`

- Server Component: `app/(app)/<ruta>/page.tsx`, carga inicial con `cargar(...)` de `@/lib/api/servidor`.
- Client Component: `src/features/<feature>/PantallaX.tsx`, acciones del usuario.
- Schema Zod: `src/features/<feature>/schema.ts`; mensajes comunes en `features/comun/mensajes.ts`.
- `src/lib/api/`: cliente HTTP único, `endpoints/<módulo>.ts`. Tipos de los DTO en `src/lib/tipos.ts`.
- `src/components/ui/`: componentes accesibles. `src/stores/`: Zustand (solo sesión y contador).
- El navegador nunca llama al backend: pasa por `app/api/proxy/[...path]` y `app/api/session`; `proxy.ts`
  protege las rutas. El JWT vive en una cookie `HttpOnly`.

### Agente: `agente/src/agente/`

- `app.py` (FastAPI: `POST /preguntar`, `GET /salud`), `agente.py` (el ciclo), `backend.py` (cliente de
  `/fragmentos`), `modelo.py` (contrato con el modelo), `gemini.py`, `traza.py`, `config.py` (solo entorno).
- `servidor_mcp/`: `__main__.py` (arranque), `bloqueo_env.py` (auditoría que corta la apertura de `.env`),
  `servidor.py` (la herramienta `preguntar_biblioteca`, con el `Server` de bajo nivel del SDK; nunca FastMCP).
- Tests en `agente/tests/`; dobles en `tests/soporte/` (backend simulado, modelos con guion, agente con guion, red
  local con proxy espía). `test_contrato.py` lee los DTO y mensajes de `backend/src`: si cambia uno de Java, cambia
  el del agente.

## Convenciones

- El controller solo maneja HTTP (rutas, `@Valid`, usuario autenticado). Las reglas y los permisos de alcance
  van en el service. El control por rol de cada endpoint se declara con `@PreAuthorize`.
- Errores con formato único `{ status, mensaje, campos }` (record `ErrorResponse`, que además lleva
  `timestamp`, `error` y `path`). Se lanzan excepciones de `common/exception` y las traduce
  `GlobalExceptionHandler`.
- Los mensajes de Zod son idénticos a los del backend. Si cambia uno, cambia el otro.
- TypeScript strict, sin `any`.
- Nunca `dangerouslySetInnerHTML`: los datos del servidor se muestran como texto.

## Reglas no negociables

- Los permisos se controlan en el servidor. Ocultar un botón no es control de acceso.
- En el asistente, los permisos van **dentro del SQL** de la búsqueda (`AlcanceDocumentos.PREDICADO_SQL`),
  nunca como filtro posterior: un fragmento que la persona no puede ver no llega al modelo.
- Nunca datos de pacientes: ni campos, ni seeds, ni fixtures, ni ejemplos.
- Los logs y métricas no llevan el texto de preguntas, respuestas ni fragmentos: solo ids, códigos y números.
- Las trazas de Langfuse llevan solo metadata: ids internos, códigos de resultado, modelo, tokens, latencias,
  similitudes y cantidades. Nunca el texto de preguntas, respuestas, fragmentos ni prompts: la captura de input
  y output va apagada.
- Nunca editar una migración aplicada (V1–V3). Un cambio de esquema es una migración nueva.
- Nunca leer, mostrar, pedir ni commitear `backend/.env` ni ninguna key. Lo bloquean los `deny` de
  `.claude/settings.json` y el hook `.claude/hooks/bloquear-env.mjs`: no busques otra forma.

## Mapa del asistente

- **Ingesta** (`biblioteca/ingesta/`): `Fragmentador` (por oraciones, con solapamiento, determinista; tamaños en
  `app.asistente.fragmentos`), `IndexadorDocumentos` (vectoriza y guarda fragmentos), `IndexacionAutomatica` (después del
  commit y al arrancar), `FragmentoRepository`.
- **Búsqueda** (`biblioteca/asistente/RecuperadorFragmentos`): SQL con pgvector y permisos; con
  `biblioteca/AlcanceDocumentos`.
- **Orquestación** (`biblioteca/asistente/AsistenteService`): habilitado (503) → límite (429) → detector de datos
  de pacientes (400) → embedding → búsqueda → umbral de similitud → modelo → validación de citas. Sin cita válida no
  hay respuesta.
- **Fragmentos** (`POST /api/biblioteca/asistente/fragmentos`, para el agente): mismas barreras, el mismo
  `LimiteConsultas` y el mismo `recuperar` que `/preguntar`, sin modelo. El proxy de Next responde 404: el agente
  llama a Spring directo con el JWT.
- **Agente** (`agente/`): primera búsqueda fija con la pregunta literal, antes de cualquier modelo (así el límite
  y el detector del backend actúan primero) → ciclo con el modelo, con tope de búsquedas (2, la literal incluida) y
  de llamadas (4) aplicado por código → validación de citas. Ante un 429 nunca espera ni reintenta: en la primera
  búsqueda devuelve 429 con el mismo `Retry-After`; en una posterior responde con lo que ya tiene y `parcial: true`
  (sin fragmentos, 429). Un 400 corta: nunca reformula para esquivar el detector.
- **Servidor MCP** (`agente/src/agente/servidor_mcp/`): una sola herramienta, que llama al `POST /preguntar` del
  agente. El JWT viene de `CENTRO_CONECTADO_JWT` y va solo al agente configurado, que lo reenvía solo a su backend:
  sin redirecciones, sin proxies del entorno (`trust_env=False`, también en el cliente del agente hacia el backend) y
  http solo para loopback. Con un token vencido, mal formado o ausente no llama a nadie. El bloqueo de `.env` se
  instala antes de importar el SDK: no lo saques ni reordenes los imports de `__main__.py` (lo controla
  `test_bloqueo_env.py`). Si `CENTRO_CONECTADO_JWT` no está definida, Claude Code carga igual el servidor y le pasa el
  texto literal `${CENTRO_CONECTADO_JWT}`: se rechaza como token mal formado (el mensaje dice «no es válido o venció»,
  verificado en una corrida real). La configuración del cliente va en `.mcp.json`, ignorado por git; el modelo es
  `.mcp.json.example`.
- **Proveedor**: interfaces en `ia/` (`ProveedorEmbeddings`, `ProveedorLlm`), implementación en `ia/gemini/`.
- **Config**: `app.asistente.*` en `application.yml`. Solo el perfil `postgres` lo habilita e importa `.env`.
- **UI**: `frontend-next/src/features/biblioteca/asistente/`.
- **Evals**: tests en `backend/src/test/java/.../biblioteca/asistente/evals/`, casos en
  `backend/src/test/resources/evals/asistente-evals.json`, corridas de nivel 2 en `docs/evals/`.

# Compact instructions

Al compactar, conservar:

- las decisiones tomadas y su motivo;
- los archivos creados o modificados;
- los resultados de tests y builds (comando, resultado y fallas pendientes).
