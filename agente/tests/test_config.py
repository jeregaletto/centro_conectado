"""Configuración: rangos del tope y de los plazos, y la key fuera del repr."""

from __future__ import annotations

import pytest

from agente.config import Config, ConfigInvalida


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
