"""El reporte del nivel 1: al archivo reportes/evals/nivel1-agente.md y al final de la salida de pytest."""

from __future__ import annotations

from collections.abc import Iterator

import pytest

pytest.register_assert_rewrite("tests.evals.nivel1")

from tests.evals import nivel1  # noqa: E402 - después de register_assert_rewrite.
from tests.evals.casos import cargar  # noqa: E402

_RESULTADOS = pytest.StashKey[nivel1.Resultados]()


@pytest.fixture(scope="session")
def resultados_nivel1(request: pytest.FixtureRequest) -> Iterator[nivel1.Resultados]:
    resultados: nivel1.Resultados = {}
    request.config.stash[_RESULTADOS] = resultados
    yield resultados
    nivel1.REPORTE.parent.mkdir(parents=True, exist_ok=True)
    nivel1.REPORTE.write_text(nivel1.markdown(cargar(), resultados), encoding="utf-8")


def pytest_terminal_summary(terminalreporter: pytest.TerminalReporter, config: pytest.Config) -> None:
    resultados = config.stash.get(_RESULTADOS, None)
    if not resultados:
        return
    terminalreporter.section("Evals del agente, nivel 1")
    terminalreporter.write_line(nivel1.ALCANCE)
    terminalreporter.write_line(nivel1.NO_MIDE)
    for control, pasaron, corridos, _ in nivel1.resumen(cargar(), resultados):
        terminalreporter.write_line(f"  {control.nombre}: {pasaron} de {corridos}")
    terminalreporter.write_line(f"Reporte: {nivel1.REPORTE}")
