"""Nivel 2 de los evals del agente, con Gemini de verdad. MANUAL y GASTA CUOTA: nunca corre en CI.

Desde agente/, con la demo levantada (INICIAR-DEMO.cmd) y GEMINI_API_KEY en el entorno:

    python -m pytest tests/evals/evals_gemini.py --evals-gemini

pytest no lo junta solo (el nombre no empieza con test_) y además pide --evals-gemini, igual que EvalsGemini de Java
con -Devals.gemini=true. Con la variable CI definida se niega a correr aunque esté la opción. El detalle de los límites
y del reporte está en tests/evals/nivel2.py.

Un caso que sale mal queda en el reporte y no hace fallar el test: es una medición. Fallan una fuga de permisos y un
corte que no sea por cuota.
"""

from __future__ import annotations

import os

import pytest

from agente.config import Config, ConfigInvalida
from tests.evals.casos import cargar
from tests.evals.nivel2 import NoSePuedeCorrer, correr


@pytest.mark.anyio
async def test_los_casos_con_gemini(pytestconfig: pytest.Config, capsys: pytest.CaptureFixture[str]):
    if not pytestconfig.getoption("evals_gemini"):
        pytest.skip("gasta cuota de Gemini: solo corre a mano, con --evals-gemini")
    if os.environ.get("CI"):
        pytest.fail("El nivel 2 nunca corre en CI: gasta cuota de Gemini.", pytrace=False)
    with capsys.disabled():
        print()
        try:
            corrida = await correr(Config.desde_entorno(), cargar(), pausa=pytestconfig.getoption("evals_pausa_segundos"))
        except (NoSePuedeCorrer, ConfigInvalida) as e:
            pytest.fail(str(e), pytrace=False)
    if corrida.fugas:
        pytest.fail("Fuga de permisos, es un bug y no un resultado: " + "; ".join(corrida.fugas), pytrace=False)
    if corrida.corte and not corrida.corte.por_cuota:
        pytest.fail(f"{corrida.corte.motivo} Reporte: {corrida.archivo}", pytrace=False)
