"""Backend simulado: imita POST /api/biblioteca/asistente/fragmentos de Spring para correr el agente sin Java, sin
base y sin Gemini.

Mismo contrato (FragmentoDto, ErrorResponse, Retry-After) y mismas barreras en el mismo orden que el backend:
JWT (401) → validación (400) → límite por persona (429, 5 por minuto; un 429 no gasta cupo) → detector de datos de
pacientes (400). El límite diario no está simulado. La búsqueda es por palabras sobre un catálogo fijo de
procedimientos internos (sin datos de pacientes), con el umbral de 0.60 y top-k 5.
"""

from __future__ import annotations

import math
import re
import time
import unicodedata
from collections import deque
from collections.abc import Callable
from typing import Any

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from agente.app import MAXIMO_PREGUNTA, MENSAJE_FORMATO, MENSAJE_PREGUNTA_LARGA, MENSAJE_PREGUNTA_VACIA, error_json
from agente.backend import MENSAJE_DATOS, MENSAJE_LIMITE, MENSAJE_SESION, RUTA_FRAGMENTOS

# El de DetectorDatosPersonales.MENSAJE (lo controla tests/test_contrato.py).
MENSAJE_DETECTOR = (
    "Sacá los datos del paciente de la pregunta (nombre, DNI, CUIL o número de historia clínica): el asistente "
    "responde sobre los documentos del centro y no puede recibir datos de pacientes."
)

VENTANA_SEGUNDOS = 60

# Las reglas del detector del backend, con las clases de Unicode que tiene re ([^\W\d_] es "una letra").
_DETECTOR = (
    re.compile(r"(?<![\d.])(?:20|23|24|27|30|33|34)[-\s.]?\d{8}[-\s.]?\d(?![\d.])"),
    re.compile(r"(?<![\d.])(?:\d{1,2}\.\d{3}\.\d{3}|\d{7,8})(?![\d.])"),
    re.compile(r"(?i)(?<![^\W\d_])(?:h\.?\s?c\.?|historia\s+cl[ií]nica)\s*(?:n(?:[°º]|ro\.?|[uú]mero)?\.?\s*)?[:#]?\s*\d{3,}"),
    re.compile(r"(?<![^\W\d_])[Pp]acientes?\s+[A-ZÁÉÍÓÚÑÜ][a-záéíóúñü]+"),
)

# fragmentoId, documentoId, título, versión, número de fragmento, texto, tiene PDF.
CATALOGO: tuple[tuple[int, int, str, str, int, str, bool], ...] = (
    (101, 1, "Cadena de frío de vacunas", "2.1", 1,
     "La heladera de vacunas se controla dos veces por día, a la mañana y a la tarde. La temperatura tiene que "
     "estar entre 2 y 8 grados.", True),
    (102, 1, "Cadena de frío de vacunas", "2.1", 2,
     "Si la temperatura sale del rango, se avisa a la jefa de enfermería y se anota en la planilla de cadena de "
     "frío.", True),
    (201, 2, "Pedido de vacaciones", "1.0", 1,
     "Las vacaciones se piden con 30 días de anticipación en el formulario de Recursos Humanos, firmado por la "
     "jefatura del sector.", False),
    (301, 3, "Limpieza de consultorios", "1.3", 1,
     "Los consultorios se limpian al terminar cada turno, con el desinfectante del office y paño descartable.",
     False),
)

_VACIAS = {
    "cada", "como", "cual", "cuales", "cuando", "cuanto", "cuantos", "cuantas", "donde", "para", "porque", "tiene",
    "tienen", "hago", "pido", "antes", "despues", "sobre", "esta", "este", "estar", "entre", "hace", "puedo", "marca",
}


def crear_backend_simulado(
    *, por_minuto: int = 5, reloj: Callable[[], float] = time.monotonic, umbral: float = 0.60, top_k: int = 5
) -> FastAPI:
    app = FastAPI(title="Backend simulado", docs_url=None, redoc_url=None, openapi_url=None)
    ventanas: dict[str, deque[float]] = {}
    app.state.aceptadas = 0

    @app.post(RUTA_FRAGMENTOS)
    async def fragmentos(request: Request) -> Any:
        ruta = request.url.path
        token = _token(request.headers.get("Authorization"))
        if token is None:
            return _error(401, MENSAJE_SESION, ruta)
        try:
            cuerpo = await request.json()
        except ValueError:
            return _error(400, MENSAJE_FORMATO, ruta)
        pregunta = cuerpo.get("pregunta") if isinstance(cuerpo, dict) else None
        if not isinstance(pregunta, str) or not pregunta.strip():
            return _error(400, MENSAJE_DATOS, ruta, campos={"pregunta": MENSAJE_PREGUNTA_VACIA})
        if len(pregunta.encode("utf-16-le", errors="surrogatepass")) // 2 > MAXIMO_PREGUNTA:
            return _error(400, MENSAJE_DATOS, ruta, campos={"pregunta": MENSAJE_PREGUNTA_LARGA})

        ahora = reloj()
        ventana = ventanas.setdefault(token, deque())
        while ventana and ventana[0] <= ahora - VENTANA_SEGUNDOS:
            ventana.popleft()
        if len(ventana) >= por_minuto:
            segundos = max(1, math.ceil(ventana[0] + VENTANA_SEGUNDOS - ahora))
            return _error(429, MENSAJE_LIMITE, ruta, encabezados={"Retry-After": str(segundos)})
        ventana.append(ahora)
        app.state.aceptadas += 1

        if any(regla.search(pregunta) for regla in _DETECTOR):
            return _error(400, MENSAJE_DATOS, ruta, campos={"pregunta": MENSAJE_DETECTOR})
        return {"fragmentos": buscar(pregunta.strip(), umbral, top_k)}

    return app


def buscar(consulta: str, umbral: float, top_k: int) -> list[dict[str, Any]]:
    """Similitud de juguete: 0.45 + 0.4 × (palabras de la consulta que están en el fragmento / palabras de la
    consulta). Solo los que llegan al umbral, de mayor a menor."""
    palabras = _palabras(consulta)
    resultados = []
    for fragmento_id, documento_id, titulo, version, numero, texto, tiene_pdf in CATALOGO:
        if not palabras:
            break
        similitud = round(0.45 + 0.4 * len(palabras & _palabras(texto)) / len(palabras), 3)
        if similitud >= umbral:
            resultados.append({
                "fragmentoId": fragmento_id,
                "documentoId": documento_id,
                "titulo": titulo,
                "version": version,
                "fragmento": numero,
                "texto": texto,
                "similitud": similitud,
                "tienePdf": tiene_pdf,
            })
    resultados.sort(key=lambda f: f["similitud"], reverse=True)
    return resultados[:top_k]


def _palabras(texto: str) -> set[str]:
    descompuesto = unicodedata.normalize("NFKD", texto.casefold())
    sin_tildes = "".join(c for c in descompuesto if not unicodedata.combining(c))
    return {p for p in re.findall(r"[a-z]+", sin_tildes) if len(p) >= 4 and p not in _VACIAS}


def _token(encabezado: str | None) -> str | None:
    if not encabezado or not encabezado.startswith("Bearer "):
        return None
    token = encabezado.removeprefix("Bearer ").strip()
    return token or None


def _error(
    status: int,
    mensaje: str,
    ruta: str,
    *,
    campos: dict[str, str] | None = None,
    encabezados: dict[str, str] | None = None,
) -> JSONResponse:
    return JSONResponse(error_json(status, mensaje, ruta, campos), status_code=status, headers=encabezados)
