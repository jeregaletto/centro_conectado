"""Las trazas y los logs llevan solo metadatos: nunca la pregunta literal, las consultas del modelo, los fragmentos,
los títulos, la respuesta ni el JWT. Se prueba por la API HTTP, con todos los loggers en DEBUG."""

from __future__ import annotations

import json
import logging

import pytest
from fastapi.testclient import TestClient

from agente.app import crear_app
from agente.config import Config
from agente.modelo import Buscar, ModeloNoDisponible, Responder
from agente.traza import Traza, registrar_en_log
from tests.soporte.guion import URL_BACKEND, BackendGuion, ModeloGuion, error, fragmento, fragmentos

PREGUNTA = "¿Cuál es el protocolo XQZLITERAL de la heladera?"
JWT = "XQZJWT.firma.token"
MARCAS = ["XQZLITERAL", "XQZREFORMULADA", "XQZTEXTO", "XQZTITULO", "XQZRESPUESTA", "XQZJWT", "XQZERROR"]

LIMITE = "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo."


def frag(fragmento_id: int) -> dict:
    return fragmento(fragmento_id, titulo=f"XQZTITULO {fragmento_id}", texto=f"XQZTEXTO del fragmento {fragmento_id}")


# Cada escenario se arma de nuevo en cada test: el backend y el modelo con guion se consumen.
ESCENARIOS = {
    "respondida con dos búsquedas": lambda: (
        BackendGuion(fragmentos(frag(11)), fragmentos(frag(12))),
        ModeloGuion(Buscar("XQZREFORMULADA heladera"), Responder(True, "XQZRESPUESTA", (11, 12))),
        200,
    ),
    "parcial por límite": lambda: (
        BackendGuion(fragmentos(frag(11)), error(429, LIMITE, retry_after="25")),
        ModeloGuion(Buscar("XQZREFORMULADA otra"), Responder(True, "XQZRESPUESTA", (11,))),
        200,
    ),
    "429 en la primera": lambda: (BackendGuion(error(429, LIMITE, retry_after="40")), ModeloGuion(), 429),
    "400 del detector": lambda: (
        BackendGuion(error(400, "Revisá los datos ingresados", campos={"pregunta": "Sacá los datos del paciente"})),
        ModeloGuion(),
        400,
    ),
    "vacía y reformulada sin resultado": lambda: (
        BackendGuion(fragmentos(), fragmentos()),
        ModeloGuion(Buscar("XQZREFORMULADA vacía")),
        200,
    ),
    "modelo sin cuota": lambda: (
        BackendGuion(fragmentos(frag(11))),
        ModeloGuion(ModeloNoDisponible("LIMITE_CUOTA", 429, "RESOURCE_EXHAUSTED")),
        503,
    ),
    "error inesperado con texto en el mensaje": lambda: (
        BackendGuion(fragmentos(frag(11))),
        ModeloGuion(RuntimeError(f"XQZERROR {PREGUNTA} XQZRESPUESTA")),
        500,
    ),
}


@pytest.mark.parametrize("nombre", list(ESCENARIOS))
def test_ni_los_logs_ni_la_traza_llevan_texto(nombre, caplog):
    backend, modelo, status = ESCENARIOS[nombre]()
    trazas: list[Traza] = []

    def registrar(traza: Traza) -> None:
        registrar_en_log(traza)
        trazas.append(traza)

    caplog.set_level(logging.DEBUG)
    app = crear_app(Config(backend_url=URL_BACKEND), modelo=modelo, transporte_backend=backend.transporte(), trazas=registrar)
    with TestClient(app) as cliente:
        r = cliente.post("/preguntar", json={"pregunta": PREGUNTA}, headers={"Authorization": f"Bearer {JWT}"})

    assert r.status_code == status
    # La traza se registró en el log de verdad, una por pregunta, y es JSON con metadatos.
    lineas = [m.getMessage() for m in caplog.records if m.name == "agente.traza"]
    assert len(lineas) == 1
    metadatos = json.loads(lineas[0].removeprefix("Pregunta al agente: "))
    assert metadatos["caracteres"] == len(PREGUNTA)
    assert metadatos["busquedas"][0]["origen"] == "LITERAL"

    registrado = caplog.text.casefold()
    traza = json.dumps([t.como_dict() for t in trazas], ensure_ascii=False).casefold()
    for marca in MARCAS:
        assert marca.casefold() not in registrado, f"{marca} apareció en los logs"
        assert marca.casefold() not in traza, f"{marca} apareció en la traza"


def test_la_traza_del_parcial_lleva_lo_que_hace_falta_para_medir():
    backend = BackendGuion(fragmentos(frag(11)), error(429, LIMITE, retry_after="25"))
    modelo = ModeloGuion(Buscar("XQZREFORMULADA otra"), Responder(True, "XQZRESPUESTA", (11,)))
    trazas: list[Traza] = []
    app = crear_app(Config(backend_url=URL_BACKEND), modelo=modelo, transporte_backend=backend.transporte(),
                    trazas=trazas.append)
    with TestClient(app) as cliente:
        cliente.post("/preguntar", json={"pregunta": PREGUNTA}, headers={"Authorization": f"Bearer {JWT}"})

    t = trazas[0].como_dict()
    assert (t["resultado"], t["parcial"], t["retry_after"], t["retry_after_valido"]) == ("RESPONDIDA", True, 25, True)
    assert (t["tope_busquedas"], t["llamadas_modelo"], t["fuentes"]) == (2, 2, 1)
    assert [b["resultado"] for b in t["busquedas"]] == ["CON_CONTEXTO", "LIMITE"]
    assert t["busquedas"][0]["similitudes"] == [0.71]
    assert t["busquedas"][0]["documentos"] == [1]
    assert t["modelos"] == ["guion-v1", "guion-v1"]
    assert (t["tokens_entrada"], t["tokens_salida"]) == (240, 60)
