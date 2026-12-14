"""Backend y modelo con guion: responden en orden lo que dice cada test y anotan lo que recibieron."""

from __future__ import annotations

import json
from collections.abc import Callable
from typing import Any

import httpx

from agente.modelo import Buscar, Estado, Paso, Responder
from agente.plazo import Plazo

URL_BACKEND = "http://backend.test"


def fragmento(
    fragmento_id: int,
    *,
    documento_id: int = 1,
    titulo: str = "Cadena de frío de vacunas",
    version: str | None = "2.1",
    numero: int = 1,
    texto: str = "La heladera de vacunas se controla dos veces por día.",
    similitud: float = 0.71,
    tiene_pdf: bool = False,
) -> dict[str, Any]:
    """Un FragmentoDto como lo serializa el backend."""
    return {
        "fragmentoId": fragmento_id,
        "documentoId": documento_id,
        "titulo": titulo,
        "version": version,
        "fragmento": numero,
        "texto": texto,
        "similitud": similitud,
        "tienePdf": tiene_pdf,
    }


def fragmentos(*lista: dict[str, Any]) -> httpx.Response:
    return httpx.Response(200, json={"fragmentos": list(lista)})


def error(
    status: int, mensaje: str, *, campos: dict[str, str] | None = None, retry_after: str | None = None
) -> httpx.Response:
    """Un ErrorResponse del backend, con Retry-After si se pide."""
    cuerpo = {
        "timestamp": "2026-12-14T17:00:00.000Z",
        "status": status,
        "error": "x",
        "mensaje": mensaje,
        "path": "/api/biblioteca/asistente/fragmentos",
        "campos": campos,
    }
    encabezados = {} if retry_after is None else {"Retry-After": retry_after}
    return httpx.Response(status, json=cuerpo, headers=encabezados)


class BackendGuion:
    """Responde en orden; si lo llaman más veces que las del guion, el test falla."""

    def __init__(self, *respuestas: httpx.Response | Exception) -> None:
        self._respuestas = list(respuestas)
        self.pedidos: list[httpx.Request] = []

    def transporte(self) -> httpx.MockTransport:
        return httpx.MockTransport(self._responder)

    def _responder(self, request: httpx.Request) -> httpx.Response:
        self.pedidos.append(request)
        if not self._respuestas:
            raise AssertionError("el agente llamó al backend más veces que las del guion")
        r = self._respuestas.pop(0)
        if isinstance(r, Exception):
            raise r
        return r

    @property
    def consultas(self) -> list[str]:
        return [json.loads(p.content)["pregunta"] for p in self.pedidos]


class ModeloGuion:
    """Devuelve los pasos del guion en orden y guarda cada estado que recibió."""

    def __init__(
        self,
        *pasos: Buscar | Responder | Exception,
        disponible: bool = True,
        nombre: str = "guion-v1",
        al_llamar: Callable[[], None] | None = None,
    ) -> None:
        self._pasos = list(pasos)
        self._disponible = disponible
        self._nombre = nombre
        self._al_llamar = al_llamar
        self.estados: list[Estado] = []

    @property
    def disponible(self) -> bool:
        return self._disponible

    @property
    def llamadas(self) -> int:
        return len(self.estados)

    async def siguiente_paso(self, estado: Estado, plazo: Plazo) -> Paso:
        self.estados.append(estado)
        if self._al_llamar:
            self._al_llamar()
        if not self._pasos:
            raise AssertionError("el agente llamó al modelo más veces que las del guion")
        paso = self._pasos.pop(0)
        if isinstance(paso, Exception):
            raise paso
        return Paso(paso, self._nombre, 120, 30)
