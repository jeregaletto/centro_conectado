import pytest


def pytest_addoption(parser: pytest.Parser) -> None:
    evals = parser.getgroup("evals del agente, nivel 2")
    evals.addoption("--evals-gemini", action="store_true", default=False,
                    help="habilita tests/evals/evals_gemini.py: GASTA CUOTA de Gemini, solo a mano")
    evals.addoption("--evals-pausa-segundos", type=float, default=6.0, help="pausa entre casos del nivel 2")


@pytest.fixture
def anyio_backend() -> str:
    return "asyncio"
