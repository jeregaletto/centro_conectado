"""La API HTTP del agente: token, validaciones, forma de la respuesta y errores con el formato del backend."""

from __future__ import annotations

from collections.abc import Iterator
from contextlib import contextmanager

import httpx
import pytest
from fastapi.testclient import TestClient

from agente.agente import SIN_RESPUESTA
from agente.app import (
    MENSAJE_FORMATO,
    MENSAJE_PREGUNTA_LARGA,
    MENSAJE_PREGUNTA_VACIA,
    crear_app,
)
from agente.backend import MENSAJE_DATOS, MENSAJE_LIMITE, MENSAJE_NO_DISPONIBLE, MENSAJE_SESION
from agente.config import Config
from agente.modelo import Buscar, Responder
from tests.soporte.guion import BackendGuion, ModeloGuion, URL_BACKEND, error, fragmento, fragmentos

CAMPOS_ERROR = {"timestamp", "status", "error", "mensaje", "path", "campos"}
AUTORIZADO = {"Authorization": "Bearer jwt-1"}


@contextmanager
def cliente(backend: BackendGuion, modelo: ModeloGuion | None = None) -> Iterator[TestClient]:
    app = crear_app(
        Config(backend_url=URL_BACKEND),
        modelo=modelo or ModeloGuion(),
        transporte_backend=backend.transporte(),
        trazas=lambda t: None,
    )
    with TestClient(app) as c:
        yield c


@pytest.mark.parametrize("encabezado", [None, "", "Basic abc", "Bearer", "Bearer   ", "Bearer a b"])
def test_sin_token_bearer_responde_401_sin_llamar_al_backend(encabezado):
    backend = BackendGuion()
    encabezados = {} if encabezado is None else {"Authorization": encabezado}
    with cliente(backend) as c:
        r = c.post("/preguntar", json={"pregunta": "hola"}, headers=encabezados)
    assert r.status_code == 401
    assert r.json()["mensaje"] == MENSAJE_SESION
    assert r.json()["error"] == "No autenticado"
    assert backend.pedidos == []


@pytest.mark.parametrize(
    ("cuerpo", "mensaje", "campos"),
    [
        (b"no es json", MENSAJE_FORMATO, None),
        (b"[]", MENSAJE_FORMATO, None),
        (b'{"pregunta": 5}', MENSAJE_FORMATO, None),
        (b"{}", MENSAJE_DATOS, {"pregunta": MENSAJE_PREGUNTA_VACIA}),
        (b'{"pregunta": "   "}', MENSAJE_DATOS, {"pregunta": MENSAJE_PREGUNTA_VACIA}),
        (('{"pregunta": "' + "a" * 501 + '"}').encode(), MENSAJE_DATOS, {"pregunta": MENSAJE_PREGUNTA_LARGA}),
        # @Size cuenta unidades UTF-16: 251 emojis son 502.
        (('{"pregunta": "' + "😀" * 251 + '"}').encode(), MENSAJE_DATOS, {"pregunta": MENSAJE_PREGUNTA_LARGA}),
    ],
)
def test_validaciones_con_los_mensajes_del_backend_sin_llamarlo(cuerpo, mensaje, campos):
    backend = BackendGuion()
    with cliente(backend) as c:
        r = c.post("/preguntar", content=cuerpo, headers={**AUTORIZADO, "Content-Type": "application/json"})
    assert r.status_code == 400
    assert set(r.json()) == CAMPOS_ERROR
    assert (r.json()["mensaje"], r.json()["campos"], r.json()["path"]) == (mensaje, campos, "/preguntar")
    assert backend.pedidos == []


def test_500_caracteres_justos_pasan():
    backend = BackendGuion(fragmentos())
    with cliente(backend, ModeloGuion(Responder(False, "No está.", ()))) as c:
        r = c.post("/preguntar", json={"pregunta": "a" * 500}, headers=AUTORIZADO)
    assert r.status_code == 200
    assert len(backend.pedidos) == 1


def test_responde_con_la_forma_de_preguntar_mas_parcial():
    backend = BackendGuion(fragmentos(fragmento(11, documento_id=7, numero=2, tiene_pdf=True)))
    with cliente(backend, ModeloGuion(Responder(True, "Dos veces por día.", (11,)))) as c:
        r = c.post("/preguntar", json={"pregunta": "¿Cada cuánto?"}, headers=AUTORIZADO)
    assert r.status_code == 200
    assert r.json() == {
        "encontrado": True,
        "respuesta": "Dos veces por día.",
        "fuentes": [{
            "documentoId": 7,
            "titulo": "Cadena de frío de vacunas",
            "version": "2.1",
            "fragmento": 2,
            "extracto": "La heladera de vacunas se controla dos veces por día.",
            "tienePdf": True,
        }],
        "parcial": False,
    }
    assert backend.pedidos[0].headers["Authorization"] == "Bearer jwt-1"


def test_parcial_true_cuando_la_segunda_busqueda_choca_con_el_limite():
    backend = BackendGuion(fragmentos(fragmento(11)), error(429, MENSAJE_LIMITE, retry_after="20"))
    modelo = ModeloGuion(Buscar("otra"), Responder(True, "Dos veces por día.", (11,)))
    with cliente(backend, modelo) as c:
        r = c.post("/preguntar", json={"pregunta": "¿Cada cuánto?"}, headers=AUTORIZADO)
    assert r.status_code == 200
    assert (r.json()["encontrado"], r.json()["parcial"]) == (True, True)
    assert "retry-after" not in r.headers


def test_429_trae_retry_after_y_el_mensaje_del_backend():
    backend = BackendGuion(error(429, MENSAJE_LIMITE, retry_after="37"))
    with cliente(backend) as c:
        r = c.post("/preguntar", json={"pregunta": "¿Cada cuánto?"}, headers=AUTORIZADO)
    assert r.status_code == 429
    assert r.headers["retry-after"] == "37"
    assert set(r.json()) == CAMPOS_ERROR
    assert (r.json()["status"], r.json()["mensaje"]) == (429, MENSAJE_LIMITE)


def test_429_sin_retry_after_del_backend_manda_60():
    backend = BackendGuion(error(429, MENSAJE_LIMITE))
    with cliente(backend) as c:
        r = c.post("/preguntar", json={"pregunta": "¿Cada cuánto?"}, headers=AUTORIZADO)
    assert (r.status_code, r.headers["retry-after"]) == (429, "60")


def test_400_del_detector_pasa_con_sus_campos():
    campos = {"pregunta": "Sacá los datos del paciente de la pregunta"}
    backend = BackendGuion(error(400, MENSAJE_DATOS, campos=campos))
    with cliente(backend) as c:
        r = c.post("/preguntar", json={"pregunta": "¿Qué turno tiene el paciente García?"}, headers=AUTORIZADO)
    assert r.status_code == 400
    assert (r.json()["mensaje"], r.json()["campos"]) == (MENSAJE_DATOS, campos)


def test_503_del_backend_pasa_con_su_mensaje_y_un_500_da_503():
    with cliente(BackendGuion(error(503, "Asistente apagado"))) as c:
        r = c.post("/preguntar", json={"pregunta": "x"}, headers=AUTORIZADO)
    assert (r.status_code, r.json()["mensaje"]) == (503, "Asistente apagado")

    with cliente(BackendGuion(httpx.Response(500))) as c:
        r = c.post("/preguntar", json={"pregunta": "x"}, headers=AUTORIZADO)
    assert (r.status_code, r.json()["mensaje"]) == (503, MENSAJE_NO_DISPONIBLE)


def test_sin_modelo_configurado_responde_503_sin_buscar():
    backend = BackendGuion()
    with cliente(backend, ModeloGuion(disponible=False)) as c:
        r = c.post("/preguntar", json={"pregunta": "x"}, headers=AUTORIZADO)
    assert (r.status_code, r.json()["mensaje"]) == (503, MENSAJE_NO_DISPONIBLE)
    assert backend.pedidos == []


def test_sin_cita_valida_responde_no_encontre():
    backend = BackendGuion(fragmentos(fragmento(11)))
    with cliente(backend, ModeloGuion(Responder(True, "Inventado.", (99,)))) as c:
        r = c.post("/preguntar", json={"pregunta": "x"}, headers=AUTORIZADO)
    assert r.json() == {"encontrado": False, "respuesta": SIN_RESPUESTA, "fuentes": [], "parcial": False}


def test_salud():
    with cliente(BackendGuion()) as c:
        assert c.get("/salud").json() == {"status": "UP"}
