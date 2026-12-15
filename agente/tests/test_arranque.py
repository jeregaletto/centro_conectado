"""El arranque (python -m agente): con una key inválida no levanta y sale con código 2, sin el valor en ningún lado;
sin key levanta y avisa. uvicorn está reemplazado: nunca abre un puerto ni llama a Gemini."""

from __future__ import annotations

import logging
import os
import subprocess
import sys
from typing import Any

import pytest

from agente import __main__ as arranque
from agente.config import MENSAJE_KEY_CARACTERES, MENSAJE_KEY_VACIA


@pytest.fixture
def uvicorn_falso(monkeypatch: pytest.MonkeyPatch) -> list[dict[str, Any]]:
    llamadas: list[dict[str, Any]] = []
    monkeypatch.setattr(arranque.uvicorn, "run", lambda app, **opciones: llamadas.append({"app": app, **opciones}))
    for nombre in ("AGENTE_HOST", "AGENTE_PUERTO"):
        monkeypatch.delenv(nombre, raising=False)
    return llamadas


def test_una_key_pegada_con_salto_de_linea_se_limpia_y_arranca(monkeypatch, uvicorn_falso, caplog):
    monkeypatch.setenv("GEMINI_API_KEY", "clave-falsa\r\n")
    caplog.set_level(logging.WARNING)

    arranque.main()

    assert [(c["host"], c["port"]) for c in uvicorn_falso] == [("127.0.0.1", 8090)]
    assert caplog.records == []


@pytest.mark.parametrize(
    ("valor", "mensaje"),
    [("clave falsa", MENSAJE_KEY_CARACTERES), ("clave\x1b[0mfalsa", MENSAJE_KEY_CARACTERES), ("  \r\n", MENSAJE_KEY_VACIA)],
)
def test_una_key_invalida_sale_con_codigo_2_sin_levantar_nada(monkeypatch, uvicorn_falso, caplog, valor, mensaje):
    monkeypatch.setenv("GEMINI_API_KEY", valor)

    with pytest.raises(SystemExit) as salida:
        arranque.main()

    assert salida.value.code == arranque.CODIGO_CONFIG_INVALIDA == 2
    assert uvicorn_falso == []
    assert [r.getMessage() for r in caplog.records if r.levelno == logging.ERROR] == [
        f"El agente no arranca: {mensaje}"
    ]


def test_sin_key_arranca_y_avisa_que_va_a_responder_503(monkeypatch, uvicorn_falso, caplog):
    monkeypatch.delenv("GEMINI_API_KEY", raising=False)
    caplog.set_level(logging.WARNING)

    arranque.main()

    assert len(uvicorn_falso) == 1
    (aviso,) = [r for r in caplog.records if r.levelno == logging.WARNING]
    assert "GEMINI_API_KEY no está definida" in aviso.getMessage()
    assert "503" in aviso.getMessage()


def test_el_proceso_real_con_una_key_invalida_sale_con_codigo_2_y_no_imprime_la_key():
    key = "SECRETO-uno SECRETO-dos"
    entorno = {**os.environ, "GEMINI_API_KEY": key, "AGENTE_PUERTO": "1"}
    # -I: sin la carpeta actual en sys.path. Sale antes de importar uvicorn.run: no abre puertos ni llama a Gemini.
    proceso = subprocess.run(
        [sys.executable, "-I", "-X", "utf8", "-m", "agente"],
        env=entorno,
        stdin=subprocess.DEVNULL,
        capture_output=True,
        text=True,
        encoding="utf-8",
        timeout=60,
    )

    assert proceso.returncode == 2
    assert MENSAJE_KEY_CARACTERES in proceso.stderr
    assert proceso.stdout == ""
    for salida in (proceso.stdout, proceso.stderr):
        assert "SECRETO" not in salida
    assert "Traceback" not in proceso.stderr
