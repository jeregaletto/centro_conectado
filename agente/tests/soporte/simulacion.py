"""Simulación por HTTP de verdad: el backend simulado y el agente (con el modelo guionado) en puertos locales.

Desde agente/:  python -m tests.soporte.simulacion
No usa Java, base, Gemini, red externa ni keys. Imprime cada pregunta con su respuesta y la traza del agente.
"""

from __future__ import annotations

import asyncio
import logging
import sys

import httpx
import uvicorn

from agente.app import crear_app
from agente.config import Config
from tests.soporte.backend_simulado import crear_backend_simulado
from tests.soporte.modelo_guionado import ModeloGuionado

HOST = "127.0.0.1"
PUERTO_BACKEND = 18080
PUERTO_AGENTE = 18090

# (qué se espera ver, token, pregunta). Límite del backend simulado: 5 búsquedas por minuto y persona.
ESCENARIOS = [
    ("Encuentra y la reformulación suma un fragmento", "token-ana", "¿Cada cuánto se controla la heladera de vacunas?"),
    ("La literal no llega al umbral; la reformulación sí", "token-ana", "¿Cuántos días antes pido la licencia anual?"),
    ("La segunda búsqueda choca con el límite: parcial", "token-ana", "¿Cómo se limpian los consultorios?"),
    ("La primera búsqueda choca con el límite: 429", "token-ana", "¿Qué hago si la heladera marca 10 grados?"),
    ("Dato de paciente: el detector corta antes del modelo", "token-beto", "¿Qué turno tiene el paciente García?"),
    ("Sin token", None, "¿Cada cuánto se controla la heladera?"),
]


def servidor(app, puerto: int) -> uvicorn.Server:
    return uvicorn.Server(uvicorn.Config(app, host=HOST, port=puerto, log_level="warning"))


async def main() -> int:
    logging.basicConfig(level=logging.INFO, format="      %(name)s | %(message)s", stream=sys.stdout)
    logging.getLogger("httpx").setLevel(logging.WARNING)

    modelo = ModeloGuionado()
    backend = servidor(crear_backend_simulado(), PUERTO_BACKEND)
    agente = servidor(crear_app(Config(backend_url=f"http://{HOST}:{PUERTO_BACKEND}"), modelo=modelo), PUERTO_AGENTE)
    tareas = [asyncio.create_task(backend.serve()), asyncio.create_task(agente.serve())]
    while not (backend.started and agente.started):
        if any(t.done() for t in tareas):
            print("No se pudo levantar algún servidor (¿puerto ocupado?)")
            return 1
        await asyncio.sleep(0.05)
    print(f"Backend simulado en http://{HOST}:{PUERTO_BACKEND} · agente en http://{HOST}:{PUERTO_AGENTE}\n")

    try:
        async with httpx.AsyncClient(base_url=f"http://{HOST}:{PUERTO_AGENTE}", timeout=10) as cliente:
            for numero, (titulo, token, pregunta) in enumerate(ESCENARIOS, start=1):
                print(f"{numero}. {titulo}")
                print(f"   POST /preguntar  {pregunta!r}  token={token or '-'}")
                encabezados = {} if token is None else {"Authorization": f"Bearer {token}"}
                antes = modelo.llamadas
                r = await cliente.post("/preguntar", json={"pregunta": pregunta}, headers=encabezados)
                cuerpo = r.json()
                linea = f"   → {r.status_code}"
                if "retry-after" in r.headers:
                    linea += f"  Retry-After: {r.headers['retry-after']}"
                if r.status_code == 200:
                    fuentes = ", ".join(f"{f['titulo']} #{f['fragmento']}" for f in cuerpo["fuentes"]) or "-"
                    linea += f"  encontrado={cuerpo['encontrado']}  parcial={cuerpo['parcial']}  fuentes: {fuentes}"
                else:
                    linea += f"  mensaje: {cuerpo['mensaje']!r}"
                    if cuerpo.get("campos"):
                        linea += f"  campos: {list(cuerpo['campos'])}"
                print(linea)
                print(f"   llamadas al modelo: {modelo.llamadas - antes}\n")
    finally:
        backend.should_exit = agente.should_exit = True
        await asyncio.gather(*tareas)
    return 0


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
