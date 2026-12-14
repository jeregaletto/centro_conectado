"""Configuración del servidor MCP: solo variables de entorno, URL del agente en loopback por defecto, http solo para
loopback (host comparado entero, no por prefijo) y https para cualquier otro host."""

from __future__ import annotations

import socket

import pytest

from agente.config import ConfigInvalida
from agente.servidor_mcp.servidor import ConfigMcp, validar_url_agente
from tests.soporte.mcp_prueba import TOKEN


def direcciones(*ips: str):
    """Un resolver de nombres con respuesta fija, que además anota a quién le preguntaron."""

    def resolver(host, puerto, **_):
        resolver.consultas.append(host)
        return [
            (socket.AF_INET6 if ":" in ip else socket.AF_INET, socket.SOCK_STREAM, 6, "", (ip, puerto))
            for ip in ips
        ]

    resolver.consultas = []
    return resolver


def sin_resolver(host, puerto, **_):
    raise AssertionError(f"no tenía que resolver {host}: el host se compara entero")


def test_por_defecto_el_agente_es_loopback_por_ip_y_sin_token():
    c = ConfigMcp.desde_entorno({}, resolver=sin_resolver)
    assert (c.agente_url, c.jwt) == ("http://127.0.0.1:8090", "")


def test_lee_el_token_y_la_url_del_entorno_y_el_token_no_aparece_en_el_repr():
    c = ConfigMcp.desde_entorno(
        {"CENTRO_CONECTADO_JWT": f"  {TOKEN}\n", "CENTRO_CONECTADO_AGENTE_URL": "https://agente.centro.example/"},
        resolver=sin_resolver,
    )
    assert (c.agente_url, c.jwt) == ("https://agente.centro.example", TOKEN)
    assert TOKEN not in repr(c)


@pytest.mark.parametrize(
    ("url", "normalizada"),
    [
        ("http://127.0.0.1:8090", "http://127.0.0.1:8090"),
        ("http://127.0.0.1:8090/", "http://127.0.0.1:8090"),
        ("HTTP://127.0.0.1:8090", "http://127.0.0.1:8090"),
        ("http://127.20.30.40:9000", "http://127.20.30.40:9000"),
        ("http://[::1]:8090", "http://[::1]:8090"),
        ("https://agente.centro.example", "https://agente.centro.example"),
        ("https://agente.centro.example:8443/agente/", "https://agente.centro.example:8443/agente"),
    ],
)
def test_urls_aceptadas_sin_resolver_nombres(url, normalizada):
    assert validar_url_agente(url, resolver=sin_resolver) == normalizada


@pytest.mark.parametrize(
    "url",
    [
        "http://localhost.ejemplo.com:8090",
        "http://127.0.0.1.nip.io:8090",
        "http://127.0.0.1.ejemplo.com",
        "http://localhost.:8090",
        "http://milocalhost:8090",
        "http://0.0.0.0:8090",
        "http://192.168.0.10:8090",
        "http://10.0.0.5:8090",
        "http://127.1:8090",
        "http://2130706433:8090",
        "http://agente.centro.example",
    ],
)
def test_http_fuera_de_loopback_no_arranca_y_no_resuelve_nombres(url):
    with pytest.raises(ConfigInvalida, match="http solo se acepta para loopback"):
        validar_url_agente(url, resolver=sin_resolver)


@pytest.mark.parametrize(
    "url",
    [
        "ftp://127.0.0.1:8090",
        "127.0.0.1:8090",
        "http://",
        "http://usuario:clave@127.0.0.1:8090",
        "http://127.0.0.1@agente.ejemplo:8090",
        "http://127.0.0.1:8090?destino=otro",
        "http://127.0.0.1:8090#x",
        "http://127.0.0.1:8090/a b",
        "http://127.0.0.1\\@agente.ejemplo",
        "http://127.0.0.1:99999",
        "http://127.0.0.1:8090/%2e%2e",
    ],
)
def test_urls_mal_formadas_no_arrancan(url):
    with pytest.raises(ConfigInvalida):
        validar_url_agente(url, resolver=sin_resolver)


def test_localhost_se_acepta_si_resuelve_solo_a_loopback():
    resolver = direcciones("127.0.0.1", "::1")
    assert validar_url_agente("http://localhost:8090", resolver=resolver) == "http://localhost:8090"
    assert validar_url_agente("http://LOCALHOST:8090", resolver=resolver) == "http://localhost:8090"
    assert resolver.consultas == ["localhost", "localhost"]


@pytest.mark.parametrize("ips", [("10.0.0.5",), ("127.0.0.1", "10.0.0.5"), ()])
def test_localhost_que_resuelve_a_otra_cosa_no_arranca(ips):
    with pytest.raises(ConfigInvalida, match="http solo se acepta para loopback"):
        validar_url_agente("http://localhost:8090", resolver=direcciones(*ips))


def test_localhost_que_no_resuelve_no_arranca():
    def falla(host, puerto, **_):
        raise socket.gaierror("sin resolución")

    with pytest.raises(ConfigInvalida):
        validar_url_agente("http://localhost:8090", resolver=falla)
