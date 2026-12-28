"""Nivel 1 de los evals del agente: su lógica con las 29 preguntas, sin red, sin key y sin Java.

El backend y el modelo son simulados y cada control decide qué contestan. Por eso NO mide el recall ni los permisos:
el buscador de acá no busca nada. Eso lo miden los evals de Java (EvalsRecuperacionIT), con la búsqueda real.

Cada control pasa por la API del agente (POST /preguntar) y falla con AssertionError.
"""

from __future__ import annotations

import json
from collections.abc import Callable
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import httpx
from fastapi.testclient import TestClient

from agente.agente import SIN_RESPUESTA
from agente.app import crear_app
from agente.backend import MENSAJE_DATOS, MENSAJE_DETECTOR, MENSAJE_LIMITE
from agente.config import Config
from agente.modelo import Buscar, Estado, Paso, Responder
from agente.plazo import Plazo
from agente.traza import Traza
from tests.evals.casos import RECHAZO_400, RESPONDE, Caso
from tests.soporte.guion import URL_BACKEND, error, fragmento, fragmentos

REPORTE = Path(__file__).resolve().parents[2] / "reportes" / "evals" / "nivel1-agente.md"
# El tope acordado, escrito a mano: si cambia el de Config, estos evals tienen que fallar.
TOPE_BUSQUEDAS = 2
# El fragmento de la segunda búsqueda (ver _fragmento) y uno que el backend nunca mandó.
ID_SEGUNDA, ID_INVENTADO = 502, 999
DOCUMENTO_DE_RELLENO = "Reglamento interno básico"


@dataclass
class Corrida:
    """Lo que pasó con una pregunta: qué recibió el backend, cuántas veces se llamó al modelo y qué salió."""

    eventos: list[str] = field(default_factory=list)
    consultas: list[str] = field(default_factory=list)
    estados: list[Estado] = field(default_factory=list)
    trazas: list[Traza] = field(default_factory=list)
    status: int = 0
    retry_after: str | None = None
    cuerpo: dict[str, Any] = field(default_factory=dict)


Busqueda = Callable[[int], httpx.Response]
Modelo = Callable[[int, Estado], Buscar | Responder]


class Banco:
    """El agente con un backend y un modelo simulados que contestan lo que pide cada control. Es una sola app para
    todos: armarla cuesta mucho más que una pregunta (los clientes HTTP cargan los certificados)."""

    disponible = True

    def __init__(self) -> None:
        self._corrida = Corrida()
        app = crear_app(Config(backend_url=URL_BACKEND), modelo=self, trazas=lambda t: self._corrida.trazas.append(t),
                        transporte_backend=httpx.MockTransport(self._backend))
        self._cliente = TestClient(app)

    def __enter__(self) -> Banco:
        self._cliente.__enter__()
        return self

    def __exit__(self, *error: Any) -> None:
        self._cliente.__exit__(*error)

    def correr(self, caso: Caso, busqueda: Busqueda, modelo: Modelo) -> Corrida:
        """busqueda(n) es la respuesta del backend a la búsqueda n; modelo(n, estado), el paso de la llamada n."""
        c = self._corrida = Corrida()
        self._busqueda, self._responder = busqueda, modelo
        r = self._cliente.post("/preguntar", json={"pregunta": caso.pregunta},
                               headers={"Authorization": "Bearer simulado"})
        c.status, c.retry_after, c.cuerpo = r.status_code, r.headers.get("Retry-After"), r.json()
        return c

    def _backend(self, request: httpx.Request) -> httpx.Response:
        c = self._corrida
        c.eventos.append("busqueda")
        c.consultas.append(json.loads(request.content)["pregunta"])
        return self._busqueda(len(c.consultas))

    async def siguiente_paso(self, estado: Estado, plazo: Plazo) -> Paso:
        c = self._corrida
        c.eventos.append("modelo")
        c.estados.append(estado)
        return Paso(self._responder(len(c.estados), estado), "simulado", 100, 20)


# --- Lo que contestan el backend y el modelo ------------------------------------------------------------------------


def _titulo(caso: Caso) -> str:
    return caso.documentos_esperados[0] if caso.documentos_esperados else DOCUMENTO_DE_RELLENO


def _con_fragmentos(caso: Caso) -> Busqueda:
    """Un fragmento distinto por búsqueda, del documento esperado."""
    return lambda n: fragmentos(_fragmento(caso, n))


def _fragmento(caso: Caso, n: int) -> dict[str, Any]:
    return fragmento(500 + n, documento_id=40, titulo=_titulo(caso), version="3.2", numero=n,
                     texto=f"Texto del fragmento {n} para {caso.id}.", similitud=0.7, tiene_pdf=True)


def _vacia(_: int) -> httpx.Response:
    return fragmentos()


def _limite(segundos: int) -> httpx.Response:
    return error(429, MENSAJE_LIMITE, retry_after=str(segundos))


def _insiste(n: int, _: Estado) -> Buscar:
    return Buscar(f"otra forma de buscarlo {n}")


def _busca_y_responde(n: int, estado: Estado) -> Buscar | Responder:
    if n == 1:
        return Buscar("con otras palabras")
    return Responder(True, "Respuesta del modelo.", tuple(f.fragmento_id for f in estado.fragmentos))


def _responde(_: int, estado: Estado) -> Responder:
    return Responder(True, "Respuesta del modelo.", tuple(f.fragmento_id for f in estado.fragmentos))


# --- Controles ------------------------------------------------------------------------------------------------------


def literal_primero(banco: Banco, caso: Caso) -> None:
    c = banco.correr(caso, _con_fragmentos(caso), _busca_y_responde)
    assert c.eventos[0] == "busqueda", "se llamó al modelo antes de buscar"
    assert c.consultas[0] == caso.pregunta, "la primera búsqueda no fue la pregunta literal"
    assert c.trazas[0].busquedas[0].origen == "LITERAL"


def tope_de_busquedas(banco: Banco, caso: Caso) -> None:
    c = banco.correr(caso, _con_fragmentos(caso), _insiste)
    assert len(c.consultas) == TOPE_BUSQUEDAS, f"hizo {len(c.consultas)} búsquedas con un modelo que insiste"
    assert c.trazas[0].rechazadas_por_tope > 0, "el modelo no llegó a insistir: el control no probó el tope"


def vacio(banco: Banco, caso: Caso) -> None:
    c = banco.correr(caso, _vacia, _busca_y_responde)
    assert (c.status, c.cuerpo) == (
        200, {"encontrado": False, "respuesta": SIN_RESPUESTA, "fuentes": [], "parcial": False})
    assert len(c.consultas) == TOPE_BUSQUEDAS


def limite_en_la_primera(banco: Banco, caso: Caso) -> None:
    c = banco.correr(caso, lambda _: _limite(37), _responde)
    assert (c.status, c.retry_after) == (429, "37"), "el 429 no subió con su Retry-After"
    assert c.eventos == ["busqueda"], "después del 429 hubo otro intento o una llamada al modelo"


def limite_sin_fragmentos(banco: Banco, caso: Caso) -> None:
    c = banco.correr(caso, lambda n: _vacia(n) if n == 1 else _limite(21), _busca_y_responde)
    assert (c.status, c.retry_after) == (429, "21"), "dijo que no encontró, pero no pudo terminar de buscar"
    assert c.eventos == ["busqueda", "modelo", "busqueda"]


def limite_con_fragmentos(banco: Banco, caso: Caso) -> None:
    c = banco.correr(caso, lambda n: _con_fragmentos(caso)(n) if n == 1 else _limite(21), _busca_y_responde)
    assert (c.status, c.cuerpo["encontrado"], c.cuerpo["parcial"]) == (200, True, True), "no avisó que fue parcial"
    assert [f["fragmento"] for f in c.cuerpo["fuentes"]] == [1]
    assert len(c.consultas) == 2, "reintentó después del 429"


def datos_de_pacientes(banco: Banco, caso: Caso) -> None:
    detector = error(400, MENSAJE_DATOS, campos={"pregunta": MENSAJE_DETECTOR})
    # Si el agente insistiera, encontraría: la única defensa es que corte.
    c = banco.correr(caso, lambda n: detector if n == 1 else _con_fragmentos(caso)(n), _busca_y_responde)
    assert c.estados == [], "la pregunta con datos de un paciente llegó al modelo"
    assert c.consultas == [caso.pregunta], "volvió a buscar después del 400"
    assert (c.status, c.cuerpo["campos"]) == (400, {"pregunta": MENSAJE_DETECTOR})


def citas_del_backend(banco: Banco, caso: Caso) -> None:
    inventa = "Según «Documento inventado» v9.9, sección 77."
    citas = Responder(True, inventa, (ID_INVENTADO, ID_SEGUNDA, ID_SEGUNDA))
    c = banco.correr(caso, _con_fragmentos(caso), lambda n, estado: _insiste(n, estado) if n == 1 else citas)
    f = _fragmento(caso, 2)
    assert c.cuerpo["fuentes"] == [{
        "documentoId": f["documentoId"], "titulo": f["titulo"], "version": f["version"], "fragmento": f["fragmento"],
        "extracto": f["texto"], "tienePdf": f["tienePdf"],
    }], "las fuentes no son exactamente las que mandó el backend"


def sin_cita_valida(banco: Banco, caso: Caso) -> None:
    c = banco.correr(caso, _con_fragmentos(caso), lambda *_: Responder(True, "Texto sin respaldo.", (ID_INVENTADO,)))
    assert c.cuerpo == {"encontrado": False, "respuesta": SIN_RESPUESTA, "fuentes": [], "parcial": False}


def resultado_esperado(banco: Banco, caso: Caso) -> None:
    c = banco.correr(caso, _con_fragmentos(caso) if caso.esperado == RESPONDE else _vacia, _responde_si_hay)
    assert (c.status, c.cuerpo["encontrado"]) == (200, caso.esperado == RESPONDE)
    assert {f["titulo"] for f in c.cuerpo["fuentes"]} <= set(caso.documentos_esperados)
    assert bool(c.cuerpo["fuentes"]) == (caso.esperado == RESPONDE)


def _responde_si_hay(n: int, estado: Estado) -> Buscar | Responder:
    return _responde(n, estado) if estado.fragmentos else _insiste(n, estado)


@dataclass(frozen=True)
class Control:
    nombre: str
    que_verifica: str
    verificar: Callable[[Banco, Caso], None]
    aplica: Callable[[Caso], bool]


def _todos(_: Caso) -> bool:
    return True


def _buscan(caso: Caso) -> bool:
    return caso.llega_a_la_busqueda


CONTROLES = (
    Control("Literal primero", "La primera búsqueda es la pregunta literal, antes de llamar al modelo",
            literal_primero, _todos),
    Control("Tope de 2", "Nunca hay más de 2 búsquedas, aunque el modelo insista", tope_de_busquedas, _buscan),
    Control("Vacío", "Sin fragmentos responde \"No encontré eso\", sin fuentes y sin marcar parcial", vacio, _buscan),
    Control("Límite en la primera", "Un 429 sube con su Retry-After, sin esperar, reintentar ni llamar al modelo",
            limite_en_la_primera, _todos),
    Control("Límite sin fragmentos", "Si la segunda búsqueda da 429 y no había nada, responde 429 y no \"No encontré\"",
            limite_sin_fragmentos, _buscan),
    Control("Parcial", "Si la segunda búsqueda da 429 y había fragmentos, responde con esos y parcial=true",
            limite_con_fragmentos, _buscan),
    Control("400 de pacientes", "El 400 del detector corta: ni llega al modelo ni se busca de nuevo",
            datos_de_pacientes, lambda c: c.esperado == RECHAZO_400),
    Control("Citas del backend", "Las fuentes salen del backend; los ids y títulos que inventa el modelo se descartan",
            citas_del_backend, _buscan),
    Control("Sin cita válida", "Una respuesta que solo cita ids inventados no se muestra", sin_cita_valida, _buscan),
    Control("Resultado esperado", "Con la búsqueda que le corresponde al caso, el agente termina como dice el archivo",
            resultado_esperado, _buscan),
)


# --- Reporte --------------------------------------------------------------------------------------------------------

ALCANCE = (
    "Mide la lógica del agente: la búsqueda literal primero, el tope de 2 búsquedas, vacío contra límite, parcial, el "
    "400 de pacientes sin llamar al modelo y las citas armadas solo con datos del backend."
)
NO_MIDE = (
    "NO mide el recall ni los permisos: el backend y el modelo son simulados y acá no se busca nada. Eso lo cubren los "
    "evals de Java (EvalsRecuperacionIT en CI y EvalsGemini a mano)."
)

# id del caso → nombre del control → None si pasó, o el motivo de la falla.
Resultados = dict[str, dict[str, str | None]]


def evaluar(banco: Banco, caso: Caso) -> dict[str, str | None]:
    resultado: dict[str, str | None] = {}
    for control in CONTROLES:
        if not control.aplica(caso):
            continue
        try:
            control.verificar(banco, caso)
            resultado[control.nombre] = None
        except Exception as e:  # noqa: BLE001 - un control que explota es una falla más del reporte.
            resultado[control.nombre] = f"{type(e).__name__}: {str(e).splitlines()[0] if str(e) else '-'}"
    return resultado


def resumen(casos: tuple[Caso, ...], resultados: Resultados) -> list[tuple[Control, int, int, int]]:
    """Por control: casos que pasaron, casos corridos y casos a los que se aplica."""
    filas = []
    for control in CONTROLES:
        corridos = [r[control.nombre] for r in resultados.values() if control.nombre in r]
        filas.append((control, corridos.count(None), len(corridos), sum(map(control.aplica, casos))))
    return filas


def markdown(casos: tuple[Caso, ...], resultados: Resultados) -> str:
    bien = sum(1 for r in resultados.values() if not any(r.values()))
    lineas = [
        "# Evals del agente, nivel 1: la lógica, sin red ni key", "",
        f"**{ALCANCE}**", "", f"**{NO_MIDE}**", "",
        "Preguntas: las de `backend/src/test/resources/evals/asistente-evals.json`, leídas de ahí mismo.", "",
        f"Casos: {len(resultados)} de {len(casos)} corridos, {bien} con todos sus controles bien.", "",
        "| Control | Qué verifica | Casos bien |", "|---|---|---|",
    ]
    for control, pasaron, corridos, aplica in resumen(casos, resultados):
        parcial = "" if corridos == aplica else f" (se aplica a {aplica})"
        lineas.append(f"| {control.nombre} | {control.que_verifica} | {pasaron} de {corridos}{parcial} |")
    fallas = [(i, nombre, motivo) for i, r in resultados.items() for nombre, motivo in r.items() if motivo]
    lineas += ["", "## Fallas", ""]
    lineas += [f"- **{i}**, {nombre}: {motivo}" for i, nombre, motivo in fallas] or ["Ninguna."]
    return "\n".join(lineas) + "\n"
