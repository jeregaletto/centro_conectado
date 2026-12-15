"""Configuración: rangos del tope y de los plazos, y la key fuera del repr."""

from __future__ import annotations

import traceback

import pytest

from agente.config import MENSAJE_KEY_CARACTERES, MENSAJE_KEY_VACIA, Config, ConfigInvalida


def test_valores_por_defecto():
    c = Config.desde_entorno({})
    assert (c.max_busquedas, c.max_llamadas_modelo, c.plazo_segundos) == (2, 4, 30.0)
    assert c.backend_url == "http://127.0.0.1:8080"
    assert c.gemini_api_key == ""


def test_lee_el_entorno():
    c = Config.desde_entorno({
        "AGENTE_BACKEND_URL": "http://api:8080",
        "AGENTE_MAX_BUSQUEDAS": "3",
        "AGENTE_MAX_LLAMADAS_MODELO": "5",
        "AGENTE_PLAZO_SEGUNDOS": "20.5",
        "GEMINI_API_KEY": " clave ",
        "GEMINI_MODELO_RESPALDO": "",
    })
    assert (c.backend_url, c.max_busquedas, c.max_llamadas_modelo, c.plazo_segundos) == ("http://api:8080", 3, 5, 20.5)
    assert c.gemini_api_key == "clave"
    assert c.gemini_modelo_respaldo == ""


@pytest.mark.parametrize(
    "entorno",
    [
        {"AGENTE_MAX_BUSQUEDAS": "0"},
        {"AGENTE_MAX_BUSQUEDAS": "4"},
        {"AGENTE_MAX_BUSQUEDAS": "dos"},
        {"AGENTE_MAX_LLAMADAS_MODELO": "0"},
        {"AGENTE_MAX_LLAMADAS_MODELO": "7"},
        {"AGENTE_PLAZO_SEGUNDOS": "0"},
        {"AGENTE_PLAZO_SEGUNDOS": "121"},
        {"AGENTE_BACKEND_URL": "ftp://api"},
        {"GEMINI_MODELO": "modelo/../otro"},
        {"GEMINI_MODELO_RESPALDO": "con espacio"},
    ],
)
def test_fuera_de_rango_no_arranca(entorno):
    with pytest.raises(ConfigInvalida):
        Config.desde_entorno(entorno)


def test_la_key_no_aparece_en_el_repr():
    assert "clave-secreta" not in repr(Config(gemini_api_key="clave-secreta"))


@pytest.mark.parametrize("pegada", ["clave-falsa\r\n", "\nclave-falsa\n", "  clave-falsa\t \r\n", "clave-falsa\n\n"])
def test_la_key_se_limpia_en_los_extremos(pegada):
    assert Config.desde_entorno({"GEMINI_API_KEY": pegada}).gemini_api_key == "clave-falsa"


def test_sin_definir_la_key_arranca_sin_modelo():
    assert Config.desde_entorno({"AGENTE_MAX_BUSQUEDAS": "2"}).gemini_api_key == ""


@pytest.mark.parametrize("valor", ["", "   ", "\r\n", "\t \n"])
def test_una_key_definida_pero_vacia_no_arranca(valor):
    with pytest.raises(ConfigInvalida) as e:
        Config.desde_entorno({"GEMINI_API_KEY": valor})
    assert str(e.value) == MENSAJE_KEY_VACIA
    assert "GEMINI_API_KEY" in MENSAJE_KEY_VACIA and "Cargala" in MENSAJE_KEY_VACIA


@pytest.mark.parametrize(
    "valor",
    [
        "SECRETO-uno SECRETO-dos",  # espacio en el medio
        "SECRETO-uno\tSECRETO-dos",
        "SECRETO-uno\r\nSECRETO-dos",  # dos pegados seguidos
        "SECRETO-uno\x00SECRETO-dos",  # control nulo
        "SECRETO-uno\x1b[0mSECRETO-dos",  # secuencia de escape de la terminal
        "SECRETO-uno\x7fSECRETO-dos",  # DEL
        "SECRETO-uno SECRETO-dos",  # espacio de no separación
        "SECRETO-uno​SECRETO-dos",  # espacio de ancho cero
        "﻿SECRETO-uno",  # BOM al principio
        "SECRETO-uno SECRETO-dos",
    ],
)
def test_una_key_con_espacios_o_controles_en_el_medio_no_arranca(valor):
    with pytest.raises(ConfigInvalida) as e:
        Config.desde_entorno({"GEMINI_API_KEY": valor})
    assert str(e.value) == MENSAJE_KEY_CARACTERES


@pytest.mark.parametrize(
    "valor",
    ["SECRETO-uno SECRETO-dos", "SECRETO-uno\x00SECRETO-dos", "SECRETO-uno\r\nSECRETO-dos", "\r\n"],
)
def test_el_mensaje_de_error_nunca_incluye_la_key(valor):
    with pytest.raises(ConfigInvalida) as e:
        Config.desde_entorno({"GEMINI_API_KEY": valor})
    visible = f"{e.value} {e.value!r} {''.join(traceback.format_exception(e.value))}"
    for trozo in ("SECRETO", "uno", "dos", valor.strip()):
        if trozo:
            assert trozo not in visible


@pytest.mark.parametrize("key", ["AIzaSyFALSA-0123456789_abcdefghijklmnopqrs", "x", "una-key-con-un-formato-nuevo.v2~3"])
def test_no_se_valida_largo_ni_prefijo(key):
    assert Config.desde_entorno({"GEMINI_API_KEY": key}).gemini_api_key == key
