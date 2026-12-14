"""De punta a punta: la API del agente contra el backend simulado (por ASGI, sin puertos), con el modelo guionado.

Una persona hace preguntas seguidas con un límite de 5 búsquedas por minuto, y cada pregunta al agente gasta hasta 2:
la tercera pregunta sale parcial y la cuarta recibe el 429 con Retry-After.
"""

from __future__ import annotations

import httpx
from fastapi.testclient import TestClient

from agente.app import crear_app
from agente.backend import MENSAJE_DATOS, MENSAJE_LIMITE
from agente.config import Config
from agente.traza import Traza
from tests.soporte.backend_simulado import MENSAJE_DETECTOR, crear_backend_simulado
from tests.soporte.modelo_guionado import ModeloGuionado


def test_una_tanda_de_preguntas_contra_el_backend_simulado():
    backend = crear_backend_simulado(reloj=lambda: 1000.0)
    modelo = ModeloGuionado()
    trazas: list[Traza] = []
    app = crear_app(
        Config(backend_url="http://backend.simulado"),
        modelo=modelo,
        transporte_backend=httpx.ASGITransport(app=backend),
        trazas=trazas.append,
    )

    def preguntar(c: TestClient, pregunta: str, token: str | None = "token-ana") -> httpx.Response:
        encabezados = {} if token is None else {"Authorization": f"Bearer {token}"}
        return c.post("/preguntar", json={"pregunta": pregunta}, headers=encabezados)

    with TestClient(app) as c:
        # 1. Encuentra con la literal y la reformulación suma otro fragmento.
        r1 = preguntar(c, "¿Cada cuánto se controla la heladera de vacunas?")
        # 2. La literal no llega al umbral; la reformulación ("vacaciones") sí.
        r2 = preguntar(c, "¿Cuántos días antes pido la licencia anual?")
        # 3. Quinta búsqueda del minuto: la literal pasa, la reformulación choca con el límite.
        r3 = preguntar(c, "¿Cómo se limpian los consultorios?")
        # 4. La primera búsqueda ya choca: 429 con Retry-After y el modelo no se llama.
        llamadas_antes = modelo.llamadas
        r4 = preguntar(c, "¿Qué hago si la heladera marca 10 grados?")
        llamadas_429 = modelo.llamadas - llamadas_antes
        # 5. Otra persona, con un dato de paciente: el detector del backend corta antes del modelo.
        r5 = preguntar(c, "¿Qué turno tiene el paciente García?", token="token-beto")
        llamadas_400 = modelo.llamadas - llamadas_antes
        # 6. Sin token.
        r6 = preguntar(c, "¿Cada cuánto se controla la heladera?", token=None)

    assert r1.status_code == 200
    assert (r1.json()["encontrado"], r1.json()["parcial"]) == (True, False)
    assert [(f["documentoId"], f["fragmento"]) for f in r1.json()["fuentes"]] == [(1, 1), (1, 2)]

    assert r2.status_code == 200
    assert (r2.json()["encontrado"], r2.json()["parcial"]) == (True, False)
    assert [f["titulo"] for f in r2.json()["fuentes"]] == ["Pedido de vacaciones"]

    assert r3.status_code == 200
    assert (r3.json()["encontrado"], r3.json()["parcial"]) == (True, True)
    assert [f["titulo"] for f in r3.json()["fuentes"]] == ["Limpieza de consultorios"]

    assert r4.status_code == 429
    assert r4.headers["retry-after"] == "60"
    assert r4.json()["mensaje"] == MENSAJE_LIMITE
    assert llamadas_429 == 0

    assert r5.status_code == 400
    assert (r5.json()["mensaje"], r5.json()["campos"]) == (MENSAJE_DATOS, {"pregunta": MENSAJE_DETECTOR})
    assert llamadas_400 == 0

    assert r6.status_code == 401

    # Cinco búsquedas aceptadas de Ana más la de Beto (el 400 del detector también gasta cupo, como en Spring).
    assert backend.state.aceptadas == 6
    assert [t.resultado for t in trazas] == ["RESPONDIDA", "RESPONDIDA", "RESPONDIDA", "LIMITE", "HTTP_400"]
    assert [[b.resultado for b in t.busquedas] for t in trazas[:3]] == [
        ["CON_CONTEXTO", "CON_CONTEXTO"],
        ["SIN_CONTEXTO", "CON_CONTEXTO"],
        ["CON_CONTEXTO", "LIMITE"],
    ]
