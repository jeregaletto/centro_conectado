"""Red de verdad para las pruebas que la necesitan: servidores en puertos efímeros de 127.0.0.1 y un "proxy" espía.

Los proxies del entorno solo actúan cuando el cliente usa la red (con un transporte simulado httpx los ignora), por
eso las pruebas de trust_env levantan servidores de verdad.
"""

from __future__ import annotations

import asyncio
import contextlib
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Any

import pytest
import uvicorn

HOST = "127.0.0.1"
_PROXIES = ("HTTP_PROXY", "HTTPS_PROXY", "ALL_PROXY", "http_proxy", "https_proxy", "all_proxy")
_SIN_PROXY = ("NO_PROXY", "no_proxy")


class _Servidor(uvicorn.Server):
    # Sin capturar señales: varios servidores a la vez dentro de pytest dejarían el Ctrl+C apuntando a uno de ellos.
    def capture_signals(self) -> contextlib.AbstractContextManager[None]:  # type: ignore[override]
        return contextlib.nullcontext()


@asynccontextmanager
async def en_puertos(*apps: Any) -> AsyncIterator[list[int]]:
    """Sirve cada app ASGI (con su lifespan) en un puerto efímero y devuelve los puertos, en el mismo orden."""
    servidores = [_Servidor(uvicorn.Config(app, host=HOST, port=0, log_level="warning")) for app in apps]
    tareas = [asyncio.create_task(s.serve()) for s in servidores]
    try:
        while not all(s.started for s in servidores):
            if any(t.done() for t in tareas):
                raise RuntimeError("no arrancó un servidor de prueba")
            await asyncio.sleep(0.02)
        yield [s.servers[0].sockets[0].getsockname()[1] for s in servidores]
    finally:
        for s in servidores:
            s.should_exit = True
        await asyncio.gather(*tareas)


class Espia:
    """Escucha como si fuera un proxy y solo cuenta las conexiones que recibe (las cierra en el acto)."""

    def __init__(self) -> None:
        self.conexiones = 0

    @asynccontextmanager
    async def escuchando(self) -> AsyncIterator[str]:
        async def atender(_: asyncio.StreamReader, escritor: asyncio.StreamWriter) -> None:
            self.conexiones += 1
            escritor.close()

        servidor = await asyncio.start_server(atender, HOST, 0)
        try:
            yield f"http://{HOST}:{servidor.sockets[0].getsockname()[1]}"
        finally:
            servidor.close()
            await servidor.wait_closed()


def proxies_del_entorno(monkeypatch: pytest.MonkeyPatch, url: str) -> None:
    """Todas las variables de proxy apuntando a url, y ninguna excepción por NO_PROXY."""
    for nombre in _SIN_PROXY:
        monkeypatch.delenv(nombre, raising=False)
    for nombre in _PROXIES:
        monkeypatch.setenv(nombre, url)
