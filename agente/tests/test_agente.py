"""El núcleo del agente: tope de búsquedas, 429 con Retry-After, parcial, 400, citas y plazo."""

from __future__ import annotations

import asyncio
import time
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

import anyio
import httpx
import pytest

from agente.agente import SIN_RESPUESTA, Agente, AgenteNoDisponible, normalizar
from agente.backend import ClienteBackend, ErrorBackend, LimiteAlcanzado
from agente.config import Config
from agente.modelo import Buscar, ModeloNoDisponible, Responder
from agente.traza import Traza
from tests.soporte.guion import URL_BACKEND, BackendGuion, ModeloGuion, error, fragmento, fragmentos

pytestmark = pytest.mark.anyio

MENSAJE_LIMITE = "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo."
PREGUNTA = "¿Cada cuánto se controla la heladera de vacunas?"


@asynccontextmanager
async def agente_con(
    backend: BackendGuion, modelo: ModeloGuion, reloj=time.monotonic, **config
) -> AsyncIterator[tuple[Agente, list[Traza]]]:
    trazas: list[Traza] = []
    async with httpx.AsyncClient(transport=backend.transporte()) as cliente:
        agente = Agente(ClienteBackend(URL_BACKEND, cliente), modelo, Config(**config), reloj=reloj, trazas=trazas.append)
        yield agente, trazas


# --- Primera búsqueda y tope -------------------------------------------------------------------------------------


async def test_la_primera_busqueda_es_la_pregunta_literal_y_va_antes_del_modelo():
    backend = BackendGuion(fragmentos(fragmento(11)))
    modelo = ModeloGuion(Responder(True, "Dos veces por día.", (11,)))
    async with agente_con(backend, modelo) as (agente, trazas):
        r = await agente.preguntar("jwt-1", f"  {PREGUNTA}  ")

    assert backend.consultas == [PREGUNTA]
    assert backend.pedidos[0].headers["Authorization"] == "Bearer jwt-1"
    # Cuando el modelo se llama por primera vez, la búsqueda literal ya pasó por el backend.
    primera = modelo.estados[0]
    assert [f.fragmento_id for f in primera.fragmentos] == [11]
    assert primera.consultas_hechas == (PREGUNTA,)
    assert primera.busquedas_restantes == 1
    assert r.encontrado and not r.parcial
    assert trazas[0].busquedas[0].origen == "LITERAL"
    assert trazas[0].resultado == "RESPONDIDA"


async def test_el_tope_lo_aplica_el_codigo_aunque_el_modelo_pida_mas():
    # Solo dos respuestas en el guion: una tercera búsqueda haría fallar el test.
    backend = BackendGuion(fragmentos(fragmento(11)), fragmentos(fragmento(12, numero=2)))
    modelo = ModeloGuion(Buscar("temperatura de la heladera"), Buscar("rango de temperatura"), Responder(True, "Sí.", (11, 12)))
    async with agente_con(backend, modelo) as (agente, trazas):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert len(backend.pedidos) == 2
    assert [e.busquedas_restantes for e in modelo.estados] == [1, 0, 0]
    assert trazas[0].rechazadas_por_tope == 1
    assert [b.origen for b in trazas[0].busquedas] == ["LITERAL", "MODELO"]
    assert [f.fragmento for f in r.fuentes] == [1, 2]


async def test_con_tope_1_solo_busca_la_literal():
    backend = BackendGuion(fragmentos(fragmento(11)))
    modelo = ModeloGuion(Buscar("otra cosa"), Responder(True, "Sí.", (11,)))
    async with agente_con(backend, modelo, max_busquedas=1) as (agente, trazas):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert len(backend.pedidos) == 1
    assert modelo.estados[0].busquedas_restantes == 0
    assert trazas[0].rechazadas_por_tope == 1
    assert r.encontrado


async def test_una_consulta_ya_buscada_no_se_manda_ni_cuenta():
    backend = BackendGuion(fragmentos(fragmento(11)), fragmentos(fragmento(12)))
    modelo = ModeloGuion(
        Buscar("CADA CUANTO se controla   la heladera de vacunas"),
        Buscar("temperatura de la heladera"),
        Responder(True, "Sí.", (11,)),
    )
    async with agente_con(backend, modelo) as (agente, trazas):
        await agente.preguntar("jwt", PREGUNTA)

    assert backend.consultas == [PREGUNTA, "temperatura de la heladera"]
    assert trazas[0].repetidas == 1
    assert [e.busquedas_restantes for e in modelo.estados] == [1, 1, 0]


def test_normalizar_ignora_mayusculas_tildes_signos_y_espacios():
    assert normalizar("¿Cada CUÁNTO   se controla?") == normalizar("cada cuanto se controla")
    assert normalizar("¡!¿?") == ""


async def test_si_la_primera_viene_vacia_el_modelo_reformula_y_encuentra():
    backend = BackendGuion(fragmentos(), fragmentos(fragmento(21, documento_id=2, titulo="Pedido de vacaciones")))
    modelo = ModeloGuion(Buscar("vacaciones anticipación"), Responder(True, "Con 30 días.", (21,)))
    async with agente_con(backend, modelo) as (agente, trazas):
        r = await agente.preguntar("jwt", "¿Cuántos días antes pido la licencia?")

    assert r.encontrado and r.fuentes[0].titulo == "Pedido de vacaciones"
    assert [b.resultado for b in trazas[0].busquedas] == ["SIN_CONTEXTO", "CON_CONTEXTO"]


async def test_sin_fragmentos_y_sin_busquedas_no_llama_al_modelo():
    backend = BackendGuion(fragmentos())
    modelo = ModeloGuion()
    async with agente_con(backend, modelo, max_busquedas=1) as (agente, trazas):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert (r.encontrado, r.respuesta, r.fuentes, r.parcial) == (False, SIN_RESPUESTA, (), False)
    assert modelo.llamadas == 0
    assert trazas[0].resultado == "SIN_CONTEXTO"


async def test_las_llamadas_al_modelo_tienen_tope():
    backend = BackendGuion(fragmentos(fragmento(11)))
    modelo = ModeloGuion(*[Buscar(PREGUNTA)] * 4)
    async with agente_con(backend, modelo) as (agente, trazas):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert modelo.llamadas == 4
    assert len(backend.pedidos) == 1
    assert not r.encontrado
    assert (trazas[0].resultado, trazas[0].repetidas) == ("SIN_RESPUESTA_DEL_MODELO", 4)


# --- 429 con Retry-After ------------------------------------------------------------------------------------------


async def test_429_en_la_primera_sube_con_su_retry_after_y_el_modelo_no_se_llama():
    backend = BackendGuion(error(429, MENSAJE_LIMITE, retry_after="37"))
    modelo = ModeloGuion()
    async with agente_con(backend, modelo) as (agente, trazas):
        with pytest.raises(LimiteAlcanzado) as e:
            await agente.preguntar("jwt", PREGUNTA)

    assert (e.value.segundos, e.value.encabezado_valido, e.value.mensaje) == (37, True, MENSAJE_LIMITE)
    assert modelo.llamadas == 0
    t = trazas[0]
    assert (t.resultado, t.retry_after, t.retry_after_valido, t.parcial) == ("LIMITE", 37, True, False)


async def test_429_en_la_segunda_con_fragmentos_responde_con_los_de_antes_y_marca_parcial():
    backend = BackendGuion(fragmentos(fragmento(11)), error(429, MENSAJE_LIMITE, retry_after="12"))
    modelo = ModeloGuion(Buscar("rango de temperatura"), Responder(True, "Dos veces por día.", (11,)))
    async with agente_con(backend, modelo) as (agente, trazas):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert (r.encontrado, r.parcial) == (True, True)
    assert [f.fragmento for f in r.fuentes] == [1]
    # Después del 429 el modelo ya no puede buscar: responde con lo que hay.
    assert modelo.estados[1].busquedas_restantes == 0
    assert [f.fragmento_id for f in modelo.estados[1].fragmentos] == [11]
    t = trazas[0]
    assert (t.resultado, t.parcial, t.retry_after, t.retry_after_valido) == ("RESPONDIDA", True, 12, True)
    assert [b.resultado for b in t.busquedas] == ["CON_CONTEXTO", "LIMITE"]


async def test_429_en_la_segunda_con_fragmentos_y_sin_cita_sigue_marcando_parcial():
    backend = BackendGuion(fragmentos(fragmento(11)), error(429, MENSAJE_LIMITE, retry_after="12"))
    modelo = ModeloGuion(Buscar("rango de temperatura"), Responder(False, "No está.", ()))
    async with agente_con(backend, modelo) as (agente, _):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert (r.encontrado, r.respuesta, r.parcial) == (False, SIN_RESPUESTA, True)


async def test_429_en_la_segunda_sin_fragmentos_sube_el_429():
    backend = BackendGuion(fragmentos(), error(429, MENSAJE_LIMITE, retry_after="45"))
    modelo = ModeloGuion(Buscar("rango de temperatura"))
    async with agente_con(backend, modelo) as (agente, trazas):
        with pytest.raises(LimiteAlcanzado) as e:
            await agente.preguntar("jwt", PREGUNTA)

    assert e.value.segundos == 45
    assert modelo.llamadas == 1
    assert (trazas[0].resultado, trazas[0].retry_after) == ("LIMITE", 45)


@pytest.mark.parametrize("encabezado", [None, "", "abc", "1.5", "-3", "Wed, 21 Oct 2026 07:28:00 GMT"])
async def test_sin_retry_after_valido_usa_60_y_lo_anota(encabezado):
    backend = BackendGuion(error(429, MENSAJE_LIMITE, retry_after=encabezado))
    async with agente_con(backend, ModeloGuion()) as (agente, trazas):
        with pytest.raises(LimiteAlcanzado) as e:
            await agente.preguntar("jwt", PREGUNTA)

    assert (e.value.segundos, e.value.encabezado_valido) == (60, False)
    assert (trazas[0].retry_after, trazas[0].retry_after_valido) == (60, False)


async def test_nunca_espera_ni_reintenta(monkeypatch):
    esperas: list[float] = []

    async def esperar(segundos: float, *args, **kwargs) -> None:
        esperas.append(segundos)

    monkeypatch.setattr(asyncio, "sleep", esperar)
    monkeypatch.setattr(anyio, "sleep", esperar)
    monkeypatch.setattr(time, "sleep", lambda s: esperas.append(s))

    casos = [
        (BackendGuion(error(429, MENSAJE_LIMITE, retry_after="30")), ModeloGuion()),
        (BackendGuion(fragmentos(fragmento(11)), error(429, MENSAJE_LIMITE, retry_after="30")),
         ModeloGuion(Buscar("otra"), Responder(True, "Sí.", (11,)))),
        (BackendGuion(error(503, "El asistente no está disponible, buscá en la biblioteca")), ModeloGuion()),
        (BackendGuion(httpx.Response(500)), ModeloGuion()),
    ]
    for backend, modelo in casos:
        async with agente_con(backend, modelo) as (agente, _):
            try:
                await agente.preguntar("jwt", PREGUNTA)
            except (ErrorBackend, AgenteNoDisponible):
                pass
        # Una sola llamada por búsqueda: nada de reintentos.
        assert len(backend.pedidos) == len(set(backend.consultas))
    assert esperas == []


# --- 400 y otros errores del backend ------------------------------------------------------------------------------

MENSAJE_DETECTOR = "Sacá los datos del paciente de la pregunta"


async def test_un_400_en_la_primera_corta_y_el_modelo_no_se_llama():
    backend = BackendGuion(error(400, "Revisá los datos ingresados", campos={"pregunta": MENSAJE_DETECTOR}))
    modelo = ModeloGuion()
    async with agente_con(backend, modelo) as (agente, trazas):
        with pytest.raises(ErrorBackend) as e:
            await agente.preguntar("jwt", "¿Qué turno tiene el paciente García?")

    assert (e.value.status, e.value.campos) == (400, {"pregunta": MENSAJE_DETECTOR})
    assert modelo.llamadas == 0
    assert trazas[0].resultado == "HTTP_400"


async def test_un_400_en_una_busqueda_posterior_corta_sin_reformular():
    backend = BackendGuion(fragmentos(fragmento(11)), error(400, "Revisá los datos ingresados", campos={"pregunta": MENSAJE_DETECTOR}))
    modelo = ModeloGuion(Buscar("otra"))
    async with agente_con(backend, modelo) as (agente, _):
        with pytest.raises(ErrorBackend) as e:
            await agente.preguntar("jwt", PREGUNTA)

    assert e.value.status == 400
    assert (modelo.llamadas, len(backend.pedidos)) == (1, 2)


@pytest.mark.parametrize("status", [401, 403, 503])
async def test_401_403_y_503_del_backend_suben_tal_cual(status):
    backend = BackendGuion(error(status, f"mensaje {status}"))
    modelo = ModeloGuion()
    async with agente_con(backend, modelo) as (agente, _):
        with pytest.raises(ErrorBackend) as e:
            await agente.preguntar("jwt", PREGUNTA)

    assert (e.value.status, e.value.mensaje) == (status, f"mensaje {status}")
    assert modelo.llamadas == 0


@pytest.mark.parametrize(
    ("respuesta", "codigo"),
    [
        (httpx.Response(500), "BACKEND_HTTP_500"),
        (httpx.Response(404), "BACKEND_HTTP_404"),
        (httpx.Response(302, headers={"Location": "http://otro.test/"}), "BACKEND_HTTP_302"),
        (httpx.ConnectError("sin red"), "BACKEND_SIN_CONEXION"),
        (httpx.ReadTimeout("lento"), "BACKEND_TIMEOUT"),
        (httpx.Response(200, text="no es json"), "BACKEND_RESPUESTA_INVALIDA"),
    ],
)
async def test_backend_caido_da_no_disponible(respuesta, codigo):
    backend = BackendGuion(respuesta)
    async with agente_con(backend, ModeloGuion()) as (agente, trazas):
        with pytest.raises(AgenteNoDisponible) as e:
            await agente.preguntar("jwt", PREGUNTA)

    assert e.value.codigo == codigo
    assert trazas[0].resultado == codigo


async def test_modelo_sin_configurar_da_no_disponible_sin_gastar_cupo():
    backend = BackendGuion()
    async with agente_con(backend, ModeloGuion(disponible=False)) as (agente, trazas):
        with pytest.raises(AgenteNoDisponible):
            await agente.preguntar("jwt", PREGUNTA)

    assert backend.pedidos == []
    assert trazas[0].resultado == "MODELO_NO_CONFIGURADO"


async def test_modelo_caido_da_no_disponible():
    backend = BackendGuion(fragmentos(fragmento(11)))
    modelo = ModeloGuion(ModeloNoDisponible("LIMITE_CUOTA", 429, "RESOURCE_EXHAUSTED"))
    async with agente_con(backend, modelo) as (agente, trazas):
        with pytest.raises(AgenteNoDisponible):
            await agente.preguntar("jwt", PREGUNTA)

    assert trazas[0].resultado == "MODELO_LIMITE_CUOTA"


# --- Citas ---------------------------------------------------------------------------------------------------------


async def test_solo_cuentan_citas_de_fragmentos_recibidos_y_las_fuentes_salen_del_backend():
    recibido = fragmento(11, documento_id=7, titulo="Cadena de frío", version="3.0", numero=4,
                         texto="Texto del fragmento.", tiene_pdf=True)
    backend = BackendGuion(fragmentos(recibido))
    modelo = ModeloGuion(Responder(True, "  Dos veces por día.  ", (99, 11, 11)))
    async with agente_con(backend, modelo) as (agente, trazas):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert r.respuesta == "Dos veces por día."
    assert len(r.fuentes) == 1
    f = r.fuentes[0]
    assert (f.documento_id, f.titulo, f.version, f.fragmento, f.extracto, f.tiene_pdf) == (
        7, "Cadena de frío", "3.0", 4, "Texto del fragmento.", True)
    assert trazas[0].fuentes == 1


async def test_sin_cita_valida_no_hay_respuesta():
    backend = BackendGuion(fragmentos(fragmento(11)))
    modelo = ModeloGuion(Responder(True, "Inventado.", (99,)))
    async with agente_con(backend, modelo) as (agente, trazas):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert (r.encontrado, r.respuesta, r.fuentes) == (False, SIN_RESPUESTA, ())
    assert trazas[0].resultado == "SIN_CITA_VALIDA"


async def test_si_el_modelo_dice_que_no_esta_responde_no_encontre():
    backend = BackendGuion(fragmentos(fragmento(11)))
    modelo = ModeloGuion(Responder(False, "No está en los documentos.", ()))
    async with agente_con(backend, modelo) as (agente, trazas):
        r = await agente.preguntar("jwt", PREGUNTA)

    assert (r.encontrado, r.respuesta) == (False, SIN_RESPUESTA)
    assert trazas[0].resultado == "NO_ENCONTRADA"


# --- Plazo ---------------------------------------------------------------------------------------------------------


async def test_plazo_agotado_corta_antes_de_la_siguiente_llamada():
    ahora = [1000.0]
    backend = BackendGuion(fragmentos(fragmento(11)))
    # El modelo tarda 31 s (plazo de 30): la búsqueda que pidió ya no se hace.
    modelo = ModeloGuion(Buscar("otra"), al_llamar=lambda: ahora.__setitem__(0, ahora[0] + 31))
    async with agente_con(backend, modelo, reloj=lambda: ahora[0]) as (agente, trazas):
        with pytest.raises(AgenteNoDisponible) as e:
            await agente.preguntar("jwt", PREGUNTA)

    assert e.value.codigo == "PLAZO_AGOTADO"
    assert len(backend.pedidos) == 1
    assert trazas[0].ms == 31_000
