"""Nivel 1: los controles de tests/evals/nivel1.py sobre cada caso, y que el reporte diga qué mide y qué no."""

from __future__ import annotations

from collections.abc import Iterator

import pytest

from tests.evals import nivel1
from tests.evals.casos import Caso, cargar

CASOS = cargar()


@pytest.fixture(scope="module")
def banco() -> Iterator[nivel1.Banco]:
    with nivel1.Banco() as b:
        yield b


@pytest.mark.parametrize("caso", CASOS, ids=lambda c: c.id)
def test_logica_del_agente(caso: Caso, banco: nivel1.Banco, resultados_nivel1: nivel1.Resultados):
    resultado = resultados_nivel1[caso.id] = nivel1.evaluar(banco, caso)
    assert resultado, "ningún control se aplica a este caso"
    assert {nombre: motivo for nombre, motivo in resultado.items() if motivo} == {}


def test_cada_control_se_aplica_a_algun_caso():
    buscan = sum(c.llega_a_la_busqueda for c in CASOS)
    aplica = {control.nombre: n for control, _, _, n in nivel1.resumen(CASOS, {})}
    assert aplica.pop("Literal primero") == aplica.pop("Límite en la primera") == len(CASOS)
    assert aplica.pop("400 de pacientes") == len(CASOS) - buscan > 0
    assert set(aplica.values()) == {buscan}


def test_el_reporte_dice_que_mide_y_que_no():
    reporte = nivel1.markdown(CASOS, {"resp-01": {"Tope de 2": "AssertionError: hizo 3"}, "resp-02": {"Tope de 2": None}})
    for parte in ("literal primero", "tope de 2", "vacío contra límite", "parcial", "sin llamar al modelo", "citas"):
        assert parte in nivel1.ALCANCE
    assert "NO mide el recall ni los permisos" in reporte and "EvalsRecuperacionIT" in reporte
    assert "Casos: 2 de 29 corridos, 1 con todos sus controles bien." in reporte
    assert "1 de 2 (se aplica a 26)" in reporte
    assert "- **resp-01**, Tope de 2: AssertionError: hizo 3" in reporte
