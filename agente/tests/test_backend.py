"""El cliente del backend: pedido, lectura de FragmentosDto, errores y Retry-After."""

from __future__ import annotations

import json

import httpx
import pytest

from agente.backend import (
    MENSAJE_DATOS,
    MENSAJE_LIMITE,
    MENSAJE_NO_DISPONIBLE,
    MENSAJE_PERMISO,
    MENSAJE_SESION,
    RUTA_FRAGMENTOS,
    BackendNoDisponible,
    ClienteBackend,
    ErrorBackend,
    Fragmento,
    LimiteAlcanzado,
    segundos_retry_after,
)
from tests.soporte.guion import URL_BACKEND, BackendGuion, error, fragmento, fragmentos

pytestmark = pytest.mark.anyio


async def buscar(*respuestas, consulta: str = "heladera", jwt: str = "jwt-1") -> tuple[list[Fragmento], BackendGuion]:
    backend = BackendGuion(*respuestas)
    async with httpx.AsyncClient(transport=backend.transporte()) as cliente:
        resultado = await ClienteBackend(URL_BACKEND + "/", cliente).buscar(jwt, consulta, timeout=5)
    return resultado, backend


@pytest.mark.parametrize(
    ("valor", "esperado"),
    [
        ("37", (37, True)),
        (" 5 ", (5, True)),
        ("0", (1, True)),
        ("86400", (86_400, True)),
        ("86401", (86_400, True)),
        (None, (60, False)),
        ("", (60, False)),
        ("abc", (60, False)),
        ("1.5", (60, False)),
        ("-3", (60, False)),
        ("+3", (60, False)),
        ("٣", (60, False)),
        ("99999999999", (60, False)),
        ("Wed, 21 Oct 2026 07:28:00 GMT", (60, False)),
    ],
)
def test_retry_after_entero_entre_1_y_un_dia_o_60(valor, esperado):
    assert segundos_retry_after(valor) == esperado


async def test_manda_la_consulta_con_el_jwt_a_la_ruta_de_fragmentos():
    _, backend = await buscar(fragmentos(), consulta="¿Cada cuánto?", jwt="abc.def.ghi")
    pedido = backend.pedidos[0]
    assert pedido.method == "POST"
    assert str(pedido.url) == URL_BACKEND + RUTA_FRAGMENTOS
    assert pedido.headers["Authorization"] == "Bearer abc.def.ghi"
    assert json.loads(pedido.content) == {"pregunta": "¿Cada cuánto?"}


async def test_lee_los_fragmentos_del_backend():
    resultado, _ = await buscar(fragmentos(
        fragmento(11, documento_id=3, titulo="T", version=None, numero=2, texto="x", similitud=0.8, tiene_pdf=True),
        fragmento(12, similitud=1),
    ))
    assert resultado[0] == Fragmento(11, 3, "T", None, 2, "x", 0.8, True)
    assert resultado[1].similitud == 1.0


@pytest.mark.parametrize(
    "cuerpo",
    [
        {},
        {"fragmentos": None},
        {"fragmentos": [{"fragmentoId": 1}]},
        {"fragmentos": [{**fragmento(1), "fragmentoId": "1"}]},
        {"fragmentos": [{**fragmento(1), "tienePdf": "true"}]},
        {"fragmentos": [{**fragmento(1), "similitud": True}]},
        [],
    ],
)
async def test_una_respuesta_con_otra_forma_es_invalida(cuerpo):
    with pytest.raises(BackendNoDisponible) as e:
        await buscar(httpx.Response(200, json=cuerpo))
    assert e.value.codigo == "RESPUESTA_INVALIDA"


async def test_429_con_mensaje_y_retry_after_del_backend():
    with pytest.raises(LimiteAlcanzado) as e:
        await buscar(error(429, "Llegaste a las 50 preguntas de hoy al asistente.", retry_after="3600"))
    assert (e.value.status, e.value.segundos, e.value.encabezado_valido) == (429, 3600, True)
    assert e.value.mensaje == "Llegaste a las 50 preguntas de hoy al asistente."


@pytest.mark.parametrize(
    ("status", "mensaje"),
    [(400, MENSAJE_DATOS), (401, MENSAJE_SESION), (403, MENSAJE_PERMISO), (429, MENSAJE_LIMITE),
     (503, MENSAJE_NO_DISPONIBLE)],
)
async def test_sin_cuerpo_legible_usa_el_mensaje_del_backend(status, mensaje):
    with pytest.raises(ErrorBackend) as e:
        await buscar(httpx.Response(status, text="<html>"))
    assert (e.value.status, e.value.mensaje, e.value.campos) == (status, mensaje, None)


async def test_los_campos_del_400_pasan_tal_cual():
    with pytest.raises(ErrorBackend) as e:
        await buscar(error(400, MENSAJE_DATOS, campos={"pregunta": "Escribí una pregunta"}))
    assert e.value.campos == {"pregunta": "Escribí una pregunta"}


async def test_un_error_no_lleva_la_consulta():
    consulta = "consulta-XQZ con texto"
    for respuesta in (httpx.Response(500), error(429, MENSAJE_LIMITE), error(400, MENSAJE_DATOS)):
        with pytest.raises((ErrorBackend, BackendNoDisponible)) as e:
            await buscar(respuesta, consulta=consulta)
        assert "XQZ" not in str(e.value)
    # La excepción de httpx (que puede traer la URL o el pedido) no queda encadenada.
    with pytest.raises(BackendNoDisponible) as e:
        await buscar(httpx.ConnectError(f"falló {consulta}"), consulta=consulta)
    assert "XQZ" not in str(e.value)
    assert e.value.__cause__ is None and e.value.__suppress_context__
