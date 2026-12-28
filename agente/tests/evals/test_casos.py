"""El formato del archivo de casos de Java, tal como lo leen los evals del agente."""

from __future__ import annotations

import copy
import json

import pytest

from tests.evals.casos import (
    ARCHIVO, BACKEND, CAMPOS, CATEGORIAS, ESPERADOS, FormatoInvalido, canarios, cargar, interpretar,
)
from tests.test_contrato import componentes

EVALS_JAVA = BACKEND / "src/test/java/com/centroconectado/api/biblioteca/asistente/evals"


@pytest.fixture
def datos() -> dict:
    return copy.deepcopy(json.loads(ARCHIVO.read_text(encoding="utf-8")))


def test_se_leen_todos_los_casos_del_archivo_de_java(datos):
    assert [c.id for c in cargar()] == [c["id"] for c in datos["casos"]]
    assert len(cargar()) == 29, "cambió la cantidad de casos: actualizá este número, el README y CLAUDE.md"


@pytest.mark.parametrize("campo", CAMPOS)
def test_un_caso_sin_un_campo_o_con_null_falla(datos, campo):
    datos["casos"][3][campo] = None
    with pytest.raises(FormatoInvalido, match=f"falta {campo}"):
        interpretar(datos)
    del datos["casos"][3][campo]
    with pytest.raises(FormatoInvalido, match=f"falta {campo}"):
        interpretar(datos)


@pytest.mark.parametrize(("cambiar", "mensaje"), [
    (lambda d: d["casos"][0].update(categoria="RESPONDIBLES"), "resp-01: categoria desconocida"),
    (lambda d: d["casos"][0].update(esperado="responde"), "resp-01: esperado desconocido"),
    (lambda d: d["casos"][0].update(categoria="  "), "resp-01: categoria tiene que ser un texto"),
    (lambda d: d["casos"][0].update(pregunta=5), "resp-01: pregunta tiene que ser un texto"),
    (lambda d: d["casos"][0].update(pregunta="a" * 501), "resp-01: pregunta de más de 500"),
    (lambda d: d["casos"][0].update(documentosEsperados="Reglamento"), "documentosEsperados tiene que ser una lista"),
    (lambda d: d["casos"][0].update(documentosEsperados=[]), "documentosEsperados va con RESPONDE"),
    (lambda d: d["casos"][0].update(documentosProhibidos=["Protocolo de pase de guardia"]), "esperado y como prohibido"),
    (lambda d: d["casos"][0].update(peso=2), "resp-01: campo desconocido 'peso'"),
    (lambda d: d["casos"][1].update(id="resp-01"), "ids repetidos: resp-01"),
    (lambda d: d["casos"][-1].update(esperado="NO_ENCONTRADO"), "dat-03: DATOS_DE_PACIENTES va con RECHAZO_400"),
    (lambda d: d["casos"].insert(0, "resp-00"), "caso 1: tiene que ser un objeto"),
    (lambda d: d.update(casos=[]), "casos tiene que ser una lista"),
    (lambda d: d.update(casos=d["casos"][:-3]), "ningún caso con categoria DATOS_DE_PACIENTES"),
    (lambda d: d.update(version=2), "version 2"),
    (lambda d: d.pop("casos"), "el archivo: falta casos"),
    (lambda d: d.update(umbral=0.6), "el archivo: campo desconocido 'umbral'"),
])
def test_un_cambio_de_formato_falla_y_dice_donde(datos, cambiar, mensaje):
    cambiar(datos)
    with pytest.raises(FormatoInvalido, match=mensaje):
        interpretar(datos)


def test_el_esquema_es_el_de_caso_eval_de_java():
    java = (EVALS_JAVA / "CasoEval.java").read_text(encoding="utf-8")
    assert componentes(str(EVALS_JAVA / "CasoEval.java"), "CasoEval") == list(CAMPOS)
    assert componentes(str(EVALS_JAVA / "SetDeEvals.java"), "SetDeEvals") == ["version", "descripcion", "casos"]
    for enum, valores in (("Esperado", ESPERADOS), ("Categoria", CATEGORIAS)):
        cuerpo = java.split(f"enum {enum} {{", 1)[1].split("\n    }", 1)[0]
        constantes = [linea.strip().rstrip(",") for linea in cuerpo.splitlines()]
        assert [c for c in constantes if c.isupper() and c.replace("_", "").isalnum()] == list(valores)


def test_cada_documento_prohibido_tiene_su_canario():
    codigos = canarios()
    prohibidos = {t for c in cargar() for t in c.documentos_prohibidos}
    assert prohibidos and prohibidos <= set(codigos)
    assert len(set(codigos.values())) == len(codigos)
    with pytest.raises(FormatoInvalido):
        canarios("class Otra {}")
