"""El servidor MCP de punta a punta: MCP → agente → backend simulado.

- Adónde va el token: solo al agente configurado, que lo reenvía solo a su backend; nunca a Gemini (con el adaptador
  real de Gemini contra un Google simulado).
- Proxies del entorno: ni el MCP ni el agente los usan (red de verdad en 127.0.0.1, con un proxy espía).
- El proceso real por stdio, arrancado en una carpeta con un .env: responde, no abre el .env y no loguea texto.
"""

from __future__ import annotations

import json
import sys
import time
from pathlib import Path
from typing import Any

import anyio
import httpx
import pytest
from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client

from agente.app import crear_app
from agente.backend import RUTA_FRAGMENTOS
from agente.config import Config
from agente.servidor_mcp.servidor import NOMBRE
from tests.soporte.backend_simulado import crear_backend_simulado
from tests.soporte.mcp_prueba import TOKEN, URL_AGENTE, Grabador, sesion, texto, token
from tests.soporte.modelo_guionado import ModeloGuionado
from tests.soporte.red import Espia, en_puertos, proxies_del_entorno

pytestmark = pytest.mark.anyio

PREGUNTA = "¿Cada cuánto se controla la heladera de vacunas?"
ESPIA = Path(__file__).resolve().parent / "soporte" / "espia_mcp.py"


def agente_con_guion(backend_url: str = "http://backend.simulado", **opciones: Any):
    """El agente con el modelo guionado. Sin backend_url de red, habla con el backend simulado por ASGI."""
    backend = crear_backend_simulado()
    if "transporte_backend" not in opciones and backend_url == "http://backend.simulado":
        opciones["transporte_backend"] = httpx.ASGITransport(app=backend)
    return crear_app(Config(backend_url=backend_url), modelo=ModeloGuionado(), trazas=lambda _: None, **opciones)


class Google:
    """Gemini simulado: devuelve los pasos en orden, como generateContent con salida JSON."""

    def __init__(self, *pasos: dict[str, Any]) -> None:
        self._pasos = list(pasos)

    def __call__(self, request: httpx.Request) -> httpx.Response:
        paso = self._pasos.pop(0)
        return httpx.Response(200, json={
            "candidates": [{"content": {"parts": [{"text": json.dumps(paso)}]}, "finishReason": "STOP"}],
            "usageMetadata": {"promptTokenCount": 500, "candidatesTokenCount": 40},
        })


async def test_el_token_va_solo_al_agente_y_el_agente_lo_reenvia_solo_a_su_backend():
    al_agente: list[httpx.Request] = []
    al_backend: list[httpx.Request] = []
    a_gemini: list[httpx.Request] = []
    google = Google(
        {"accion": "BUSCAR", "consulta": "temperatura heladera rango", "encontrado": False, "fragmentosUsados": [],
         "respuesta": ""},
        {"accion": "RESPONDER", "encontrado": True, "fragmentosUsados": [101, 102],
         "respuesta": "Dos veces por día; si la temperatura sale del rango, se avisa a la jefa de enfermería."},
    )
    agente = crear_app(
        Config(backend_url="http://backend.simulado", gemini_api_key="clave-de-prueba",
               gemini_url_base="https://gemini.test/v1beta", gemini_modelo="principal", gemini_modelo_respaldo=""),
        transporte_backend=Grabador(httpx.ASGITransport(app=crear_backend_simulado()), al_backend),
        transporte_modelo=Grabador(httpx.MockTransport(google), a_gemini),
        trazas=lambda _: None,
    )

    async with agente.router.lifespan_context(agente), sesion(
        Grabador(httpx.ASGITransport(app=agente), al_agente)
    ) as cliente:
        resultado = await cliente.call_tool(NOMBRE, {"pregunta": PREGUNTA})

    assert resultado.isError is False, texto(resultado)
    assert [(f["documentoId"], f["fragmento"]) for f in resultado.structuredContent["fuentes"]] == [(1, 1), (1, 2)]

    # Punta 1: el MCP manda el token solo al agente configurado.
    assert [str(p.url) for p in al_agente] == [f"{URL_AGENTE}/preguntar"]
    assert [p.headers["Authorization"] for p in al_agente] == [f"Bearer {TOKEN}"]
    # Punta 2: el agente lo reenvía solo a su backend...
    assert [(p.url.host, p.url.path) for p in al_backend] == [("backend.simulado", RUTA_FRAGMENTOS)] * 2
    assert {p.headers["Authorization"] for p in al_backend} == {f"Bearer {TOKEN}"}
    # ...y nunca a Gemini: ni en la URL, ni en un encabezado, ni en el cuerpo (tampoco sus datos).
    assert len(a_gemini) == 2
    for pedido in a_gemini:
        assert pedido.url.host == "gemini.test"
        assert "authorization" not in pedido.headers
        for parte in (TOKEN, TOKEN.split(".")[1], "terapista"):
            assert parte not in str(pedido.url)
            assert all(parte not in valor for valor in pedido.headers.values())
            assert parte not in pedido.content.decode()


async def test_el_mcp_no_usa_los_proxies_del_entorno(monkeypatch):
    espia = Espia()
    async with espia.escuchando() as url_espia, en_puertos(agente_con_guion()) as (puerto,):
        proxies_del_entorno(monkeypatch, url_espia)
        # Sin transporte simulado: el MCP sale a la red de verdad, donde actuarían los proxies.
        async with sesion(None, url=f"http://127.0.0.1:{puerto}") as cliente:
            resultado = await cliente.call_tool(NOMBRE, {"pregunta": PREGUNTA})

    assert espia.conexiones == 0
    assert resultado.isError is False, texto(resultado)


async def test_el_agente_no_usa_los_proxies_del_entorno_hacia_el_backend(monkeypatch):
    espia = Espia()
    backend = crear_backend_simulado()
    async with espia.escuchando() as url_espia, en_puertos(backend) as (puerto_backend,):
        proxies_del_entorno(monkeypatch, url_espia)
        # El cliente del agente hacia el backend se crea en su arranque, ya con los proxies en el entorno.
        agente = agente_con_guion(backend_url=f"http://127.0.0.1:{puerto_backend}")
        async with en_puertos(agente) as (puerto_agente,), httpx.AsyncClient(trust_env=False) as cliente:
            r = await cliente.post(
                f"http://127.0.0.1:{puerto_agente}/preguntar",
                json={"pregunta": PREGUNTA},
                headers={"Authorization": f"Bearer {TOKEN}"},
            )

    assert espia.conexiones == 0
    assert r.status_code == 200, r.text
    assert backend.state.aceptadas == 2


async def test_por_stdio_el_proceso_real_responde_sin_abrir_el_env_ni_loguear_texto(tmp_path):
    (tmp_path / ".env").write_text("FASTMCP_PORT=9876\n", encoding="utf-8")
    eventos_espia = tmp_path / "espia.jsonl"
    stderr = tmp_path / "stderr.txt"
    jwt = token(exp=time.time() + 3600, iat=time.time())

    with anyio.fail_after(90):
        async with en_puertos(agente_con_guion()) as (puerto,):
            parametros = StdioServerParameters(
                command=sys.executable,
                args=["-I", "-X", "utf8", str(ESPIA)],
                cwd=tmp_path,
                env={
                    "CENTRO_CONECTADO_JWT": jwt,
                    "CENTRO_CONECTADO_AGENTE_URL": f"http://127.0.0.1:{puerto}",
                    "ESPIA_SALIDA": str(eventos_espia),
                },
            )
            with stderr.open("w", encoding="utf-8") as errlog:
                async with (
                    stdio_client(parametros, errlog=errlog) as (lectura, escritura),
                    ClientSession(lectura, escritura) as cliente,
                ):
                    await cliente.initialize()
                    herramientas = (await cliente.list_tools()).tools
                    resultado = await cliente.call_tool(NOMBRE, {"pregunta": PREGUNTA})

    assert [h.name for h in herramientas] == [NOMBRE]
    assert resultado.isError is False, texto(resultado)
    datos = resultado.structuredContent
    assert [(f["documentoId"], f["fragmento"]) for f in datos["fuentes"]] == [(1, 1), (1, 2)]

    eventos = [tuple(json.loads(linea)) for linea in eventos_espia.read_text(encoding="utf-8").splitlines()]
    assert ("open_env", None) not in eventos
    primer_import = next(i for i, (evento, _) in enumerate(eventos) if evento == "import")
    assert eventos.index(("auditoria", "bloqueo_env")) < primer_import

    log = stderr.read_text(encoding="utf-8")
    assert "resultado=RESPONDIDA status=200" in log
    assert "parcial=false fuentes=2" in log
    for prohibido in (jwt, jwt.split(".")[1], PREGUNTA, datos["respuesta"], *(f["extracto"] for f in datos["fuentes"])):
        assert prohibido not in log
