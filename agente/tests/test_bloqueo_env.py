"""El bloqueo de archivos .env del servidor MCP.

- Qué nombres cuenta como .env.
- Que en un proceso corta de verdad cualquier apertura (también la de FastMCP, que sin el bloqueo lee el .env de la
  carpeta de arranque) y deja abrir el resto.
- Que en el arranque real (python -m agente.servidor_mcp) se instala antes de cualquier import del SDK: si alguien
  reordena los imports, esta prueba falla.

Lo que instala la auditoría corre en un proceso aparte: no se puede desinstalar y no tiene que quedar en pytest.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path

import pytest

from agente.servidor_mcp.bloqueo_env import MENSAJE, es_env

ESPIA = Path(__file__).resolve().parent / "soporte" / "espia_mcp.py"
# Un .env de mentira, con una opción inofensiva de FastMCP.
CONTENIDO_ENV = "FASTMCP_PORT=9876\n"


def entorno(**extra: str) -> dict[str, str]:
    e = {k: v for k, v in os.environ.items() if not k.upper().startswith(("CENTRO_CONECTADO_", "FASTMCP_"))}
    return {**e, **extra}


def correr(args: list[str], carpeta: Path, **extra: str) -> subprocess.CompletedProcess[str]:
    # -I: sin PYTHONPATH ni la carpeta actual en sys.path, así la carpeta de prueba no aporta módulos.
    # -X utf8: la salida en UTF-8 también en Windows (-I ignora PYTHONIOENCODING).
    return subprocess.run(
        [sys.executable, "-I", "-X", "utf8", *args],
        cwd=carpeta,
        env=entorno(**extra),
        stdin=subprocess.DEVNULL,
        capture_output=True,
        text=True,
        encoding="utf-8",
        timeout=120,
    )


@pytest.fixture
def carpeta_con_env(tmp_path: Path) -> Path:
    (tmp_path / ".env").write_text(CONTENIDO_ENV, encoding="utf-8")
    return tmp_path


@pytest.mark.parametrize(
    "ruta",
    [".env", ".ENV", ".env.local", ".env-produccion", ".env_x", ".env.", ".env ", ".env:flujo", "C:\\centro\\.env",
     "/centro/backend/.env", b"/centro/.env", Path("backend") / ".env"],
)
def test_cuenta_como_env(ruta):
    assert es_env(ruta)


@pytest.mark.parametrize(
    "ruta", [".venv", ".venv/lib/x.py", "x.env", "entorno.py", ".envrc", "env", "/centro/.env/../otro", 3, None]
)
def test_no_cuenta_como_env(ruta):
    assert not es_env(ruta)


def test_en_un_proceso_corta_toda_apertura_de_un_env_y_deja_el_resto(carpeta_con_env):
    codigo = """
import json, os, pathlib
from agente.servidor_mcp import bloqueo_env
bloqueo_env.instalar()
bloqueo_env.instalar()
resultado = {}
def probar(nombre, abrir):
    try:
        abrir()
        resultado[nombre] = "abrió"
    except PermissionError as e:
        resultado[nombre] = str(e)
probar("open", lambda: open(".env").close())
probar("escritura", lambda: open(".env", "a").close())
probar("os.open", lambda: os.close(os.open(".env", os.O_RDONLY)))
probar("pathlib", lambda: pathlib.Path(".env").read_text())
probar("absoluta", lambda: open(os.path.abspath(".env")).close())
probar("local", lambda: open(".env.local", "w").close())
probar("otro", lambda: open("otro.txt", "w").close())
print(json.dumps({"instalado": bloqueo_env.instalado(), **resultado}))
"""
    proceso = correr(["-c", codigo], carpeta_con_env)

    assert proceso.returncode == 0, proceso.stderr
    resultado = json.loads(proceso.stdout)
    assert resultado.pop("instalado") is True
    assert resultado.pop("otro") == "abrió"
    assert resultado == dict.fromkeys(["open", "escritura", "os.open", "pathlib", "absoluta", "local"], MENSAJE)
    assert (carpeta_con_env / ".env").read_text(encoding="utf-8") == CONTENIDO_ENV
    assert not (carpeta_con_env / ".env.local").exists()


def test_fastmcp_abre_el_env_de_la_carpeta_y_el_bloqueo_se_lo_impide(carpeta_con_env):
    # Sin el bloqueo, una auditoría que solo anota: FastMCP abre y lee el .env de la carpeta al crearse (en la 1.30
    # sus propios valores le ganan a los del archivo, pero el archivo se lee igual).
    sin_bloqueo = correr(
        ["-c", """
import sys
from agente.servidor_mcp.bloqueo_env import es_env
aperturas = []
sys.addaudithook(lambda evento, args: aperturas.append(1) if evento == "open" and args and es_env(args[0]) else None)
from mcp.server.fastmcp import FastMCP
FastMCP("x")
print(len(aperturas))
"""],
        carpeta_con_env,
    )
    con_bloqueo = correr(
        ["-c", """
from agente.servidor_mcp import bloqueo_env
bloqueo_env.instalar()
from mcp.server.fastmcp import FastMCP
try:
    print(FastMCP("x").settings.port)
except PermissionError as e:
    print("bloqueado:", e)
"""],
        carpeta_con_env,
    )

    assert sin_bloqueo.returncode == 0, sin_bloqueo.stderr
    assert int(sin_bloqueo.stdout) >= 1
    assert con_bloqueo.stdout.strip() == f"bloqueado: {MENSAJE}", con_bloqueo.stderr


def test_en_el_arranque_real_la_auditoria_se_instala_antes_que_cualquier_import_del_sdk(carpeta_con_env):
    salida = carpeta_con_env / "espia.jsonl"
    proceso = correr([str(ESPIA)], carpeta_con_env, ESPIA_SALIDA=str(salida))

    # Sin token arranca igual (avisa por stderr) y sale al cerrarse stdin.
    assert proceso.returncode == 0, proceso.stderr
    assert proceso.stdout == ""
    eventos = [tuple(json.loads(linea)) for linea in salida.read_text(encoding="utf-8").splitlines()]
    imports = [i for i, (evento, _) in enumerate(eventos) if evento == "import"]
    assert ("import", "mcp") in eventos, "el SDK no se importó: la prueba no probaría nada"
    assert eventos.index(("auditoria", "bloqueo_env")) < imports[0]
    assert ("auditoria", "otra") not in eventos
    assert ("open_env", None) not in eventos
