"""API HTTP del agente.

POST /preguntar con {"pregunta": "..."} y el JWT de la persona en Authorization (el mismo que emite el backend; el
agente no lo valida, lo reenvía y el backend decide). Responde como /api/biblioteca/asistente/preguntar
({encontrado, respuesta, fuentes}), más "parcial": true cuando una búsqueda posterior chocó con el límite y la
respuesta sale solo de los fragmentos de antes, para que la UI pueda avisarlo.

Los errores tienen el formato del backend, {timestamp, status, error, mensaje, path, campos}, y el 429 trae
Retry-After. Las validaciones y sus mensajes son los del backend: si cambia uno, cambia el otro (lo controla
tests/test_contrato.py).
"""

from __future__ import annotations

import logging
import time
from collections.abc import AsyncIterator, Callable
from contextlib import asynccontextmanager
from datetime import UTC, datetime
from http import HTTPStatus
from typing import Any

import httpx
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from agente.agente import Agente, AgenteNoDisponible, Fuente, Respuesta
from agente.backend import (
    MENSAJE_DATOS,
    MENSAJE_NO_DISPONIBLE,
    MENSAJE_SESION,
    ClienteBackend,
    ErrorBackend,
    LimiteAlcanzado,
)
from agente.config import Config
from agente.gemini import GeminiModelo
from agente.modelo import ProveedorModelo
from agente.plazo import Reloj
from agente.traza import Traza, registrar_en_log

log = logging.getLogger(__name__)

# Los de PreguntaRequest y GlobalExceptionHandler del backend.
MAXIMO_PREGUNTA = 500
MENSAJE_PREGUNTA_VACIA = "Escribí una pregunta"
MENSAJE_PREGUNTA_LARGA = "La pregunta puede tener hasta 500 caracteres"
MENSAJE_FORMATO = "La solicitud tiene un formato inválido"
MENSAJE_INTERNO = "Error interno"

# El campo "error" del backend para 401 y 403. El resto usa la frase del status.
_ERRORES = {401: "No autenticado", 403: "Sin permiso"}


def crear_app(
    config: Config | None = None,
    *,
    modelo: ProveedorModelo | None = None,
    transporte_backend: httpx.AsyncBaseTransport | None = None,
    transporte_modelo: httpx.AsyncBaseTransport | None = None,
    reloj: Reloj = time.monotonic,
    trazas: Callable[[Traza], None] = registrar_en_log,
) -> FastAPI:
    config = config or Config.desde_entorno()

    @asynccontextmanager
    async def ciclo(app: FastAPI) -> AsyncIterator[None]:
        async with (
            # trust_env=False: el JWT va directo al backend configurado. Con el valor por defecto, httpx tomaría
            # HTTP_PROXY/HTTPS_PROXY/ALL_PROXY (o el proxy del sistema en Windows) y el token pasaría por ese proxy.
            # Un proxy obligatorio se configura explícito acá, no por variable de entorno.
            httpx.AsyncClient(transport=transporte_backend, trust_env=False) as cliente_backend,
            httpx.AsyncClient(transport=transporte_modelo) as cliente_modelo,
        ):
            app.state.agente = Agente(
                ClienteBackend(config.backend_url, cliente_backend),
                modelo or GeminiModelo(config, cliente_modelo),
                config,
                reloj=reloj,
                trazas=trazas,
            )
            yield

    app = FastAPI(title="Agente de la Biblioteca", lifespan=ciclo, docs_url=None, redoc_url=None, openapi_url=None)

    @app.get("/salud")
    async def salud() -> dict[str, str]:
        return {"status": "UP"}

    @app.post("/preguntar")
    async def preguntar(request: Request) -> JSONResponse:
        ruta = request.url.path
        jwt = _jwt(request.headers.get("Authorization"))
        if jwt is None:
            return _error(401, MENSAJE_SESION, ruta)
        pregunta = await _leer_pregunta(request)
        if isinstance(pregunta, JSONResponse):
            return pregunta
        agente: Agente = request.app.state.agente
        try:
            respuesta = await agente.preguntar(jwt, pregunta)
        except LimiteAlcanzado as e:
            return _error(429, e.mensaje, ruta, encabezados={"Retry-After": str(e.segundos)})
        except ErrorBackend as e:
            return _error(e.status, e.mensaje, ruta, campos=e.campos)
        except AgenteNoDisponible:
            return _error(503, MENSAJE_NO_DISPONIBLE, ruta)
        except Exception as e:  # noqa: BLE001 - solo el tipo al log: el mensaje podría traer datos.
            log.error("Error inesperado en el agente: tipo=%s", type(e).__name__)
            return _error(500, MENSAJE_INTERNO, ruta)
        return JSONResponse(respuesta_json(respuesta))

    return app


def respuesta_json(r: Respuesta) -> dict[str, Any]:
    return {
        "encontrado": r.encontrado,
        "respuesta": r.respuesta,
        "fuentes": [fuente_json(f) for f in r.fuentes],
        "parcial": r.parcial,
    }


def fuente_json(f: Fuente) -> dict[str, Any]:
    return {
        "documentoId": f.documento_id,
        "titulo": f.titulo,
        "version": f.version,
        "fragmento": f.fragmento,
        "extracto": f.extracto,
        "tienePdf": f.tiene_pdf,
    }


def error_json(status: int, mensaje: str, ruta: str, campos: dict[str, str] | None = None) -> dict[str, Any]:
    return {
        "timestamp": datetime.now(UTC).isoformat(timespec="milliseconds").replace("+00:00", "Z"),
        "status": status,
        "error": _ERRORES.get(status, HTTPStatus(status).phrase),
        "mensaje": mensaje,
        "path": ruta,
        "campos": campos,
    }


def _error(
    status: int,
    mensaje: str,
    ruta: str,
    *,
    campos: dict[str, str] | None = None,
    encabezados: dict[str, str] | None = None,
) -> JSONResponse:
    return JSONResponse(error_json(status, mensaje, ruta, campos), status_code=status, headers=encabezados)


def _jwt(encabezado: str | None) -> str | None:
    if not encabezado:
        return None
    esquema, _, token = encabezado.strip().partition(" ")
    token = token.strip()
    if esquema.lower() != "bearer" or not token or " " in token:
        return None
    return token


async def _leer_pregunta(request: Request) -> str | JSONResponse:
    ruta = request.url.path
    try:
        cuerpo = await request.json()
    except ValueError:
        return _error(400, MENSAJE_FORMATO, ruta)
    if not isinstance(cuerpo, dict):
        return _error(400, MENSAJE_FORMATO, ruta)
    pregunta = cuerpo.get("pregunta")
    if pregunta is not None and not isinstance(pregunta, str):
        return _error(400, MENSAJE_FORMATO, ruta)
    if pregunta is None or not pregunta.strip():
        return _error(400, MENSAJE_DATOS, ruta, campos={"pregunta": MENSAJE_PREGUNTA_VACIA})
    if _largo_java(pregunta) > MAXIMO_PREGUNTA:
        return _error(400, MENSAJE_DATOS, ruta, campos={"pregunta": MENSAJE_PREGUNTA_LARGA})
    return pregunta


def _largo_java(texto: str) -> int:
    """El largo como lo cuenta @Size en Java (unidades UTF-16): un emoji cuenta 2."""
    return len(texto.encode("utf-16-le", errors="surrogatepass")) // 2
