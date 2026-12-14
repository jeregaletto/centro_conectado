"""Soporte para las pruebas del servidor MCP: agente con guion, grabador de pedidos y tokens de prueba.

Los tokens tienen la forma de un JWT pero una firma inventada: el MCP solo lee exp e iat, y la firma la valida el
backend (acá, simulado).
"""

from __future__ import annotations

import base64
import json
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from datetime import UTC, datetime, timedelta, timezone
from typing import Any

import httpx
from mcp import ClientSession, types
from mcp.shared.memory import create_connected_server_and_client_session

from agente.servidor_mcp.servidor import NOMBRE, ConfigMcp, crear_servidor

URL_AGENTE = "http://127.0.0.1:8090"
# 21:40 del 14/12 en Buenos Aires (UTC-3): el ejemplo del mensaje de token vencido.
VENCE = datetime(2026, 12, 15, 0, 40, tzinfo=UTC).timestamp()
ZONA = timezone(timedelta(hours=-3))
AHORA = VENCE - 3600


def b64(datos: Any) -> str:
    texto = datos if isinstance(datos, str) else json.dumps(datos)
    return base64.urlsafe_b64encode(texto.encode()).rstrip(b"=").decode()


def token(*, exp: float = VENCE, iat: float | None = VENCE - 12 * 3600, firma: str = "firma-de-prueba") -> str:
    datos: dict[str, Any] = {"sub": "enfermero", "exp": exp}
    if iat is not None:
        datos["iat"] = iat
    return f"{b64({'alg': 'HS256', 'typ': 'JWT'})}.{b64(datos)}.{firma}"


TOKEN = token()


def fuente(
    *,
    documento_id: int = 1,
    titulo: str = "Cadena de frío de vacunas",
    version: str | None = "2.1",
    fragmento: int = 1,
    extracto: str = "La heladera de vacunas se controla dos veces por día.",
    tiene_pdf: bool = True,
) -> dict[str, Any]:
    """Una fuente como la devuelve el agente (FuenteDto)."""
    return {
        "documentoId": documento_id,
        "titulo": titulo,
        "version": version,
        "fragmento": fragmento,
        "extracto": extracto,
        "tienePdf": tiene_pdf,
    }


def respuesta(
    *fuentes: dict[str, Any],
    encontrado: bool = True,
    texto: str = "Dos veces por día, a la mañana y a la tarde.",
    parcial: bool = False,
) -> dict[str, Any]:
    return {"encontrado": encontrado, "respuesta": texto, "fuentes": list(fuentes), "parcial": parcial}


def error(status: int, mensaje: str, *, campos: dict[str, str] | None = None, retry_after: str | None = None) -> httpx.Response:
    cuerpo = {
        "timestamp": "2026-12-14T17:00:00.000Z",
        "status": status,
        "error": "x",
        "mensaje": mensaje,
        "path": "/preguntar",
        "campos": campos,
    }
    return httpx.Response(status, json=cuerpo, headers={} if retry_after is None else {"Retry-After": retry_after})


class AgenteGuion:
    """El agente, con respuestas en orden. Si el MCP lo llama más veces que las del guion, el test falla."""

    def __init__(self, *respuestas: httpx.Response | dict[str, Any] | Exception) -> None:
        self._respuestas = list(respuestas)
        self.pedidos: list[httpx.Request] = []

    def transporte(self) -> httpx.MockTransport:
        return httpx.MockTransport(self._responder)

    def _responder(self, request: httpx.Request) -> httpx.Response:
        self.pedidos.append(request)
        if not self._respuestas:
            raise AssertionError("el MCP llamó al agente más veces que las del guion")
        r = self._respuestas.pop(0)
        if isinstance(r, Exception):
            raise r
        return httpx.Response(200, json=r) if isinstance(r, dict) else r


class Grabador(httpx.AsyncBaseTransport):
    """Envuelve un transporte y anota cada pedido que pasa por él, con su cuerpo ya leído."""

    def __init__(self, interno: httpx.AsyncBaseTransport, pedidos: list[httpx.Request]) -> None:
        self._interno = interno
        self.pedidos = pedidos

    async def handle_async_request(self, request: httpx.Request) -> httpx.Response:
        await request.aread()
        self.pedidos.append(request)
        return await self._interno.handle_async_request(request)


@asynccontextmanager
async def sesion(
    agente: AgenteGuion | httpx.AsyncBaseTransport | None = None,
    *,
    jwt: str = TOKEN,
    url: str = URL_AGENTE,
    reloj: float = AHORA,
) -> AsyncIterator[ClientSession]:
    """Un cliente MCP en memoria contra el servidor, que habla con el agente por el transporte dado."""
    transporte = agente.transporte() if isinstance(agente, AgenteGuion) else agente
    servidor = crear_servidor(ConfigMcp(agente_url=url, jwt=jwt), transporte=transporte, reloj=lambda: reloj, zona=ZONA)
    async with create_connected_server_and_client_session(servidor) as cliente:
        yield cliente


async def preguntar(agente: AgenteGuion, argumentos: Any = None, **opciones: Any) -> types.CallToolResult:
    if argumentos is None:
        argumentos = {"pregunta": "¿Cada cuánto se controla la heladera de vacunas?"}
    async with sesion(agente, **opciones) as cliente:
        return await cliente.call_tool(NOMBRE, argumentos)


def texto(resultado: types.CallToolResult) -> str:
    (contenido,) = resultado.content
    assert isinstance(contenido, types.TextContent)
    return contenido.text
