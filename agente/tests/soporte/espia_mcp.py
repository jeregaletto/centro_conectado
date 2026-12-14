"""Corre python -m agente.servidor_mcp bajo una auditoría espía, para probar el arranque real en un proceso aparte.

Anota en el archivo de ESPIA_SALIDA, una línea JSON por evento y en el orden en que pasan:
- ["auditoria", "bloqueo_env"] cuando bloqueo_env.instalar() agrega su auditoría (u "otra" si la agrega otro código);
- ["import", módulo] para los imports del SDK, de pydantic-settings y de python-dotenv;
- ["open_env", null] por cada intento de abrir un archivo .env (el bloqueo lo corta después de este registro).

Uso: python -I tests/soporte/espia_mcp.py  (con ESPIA_SALIDA en el entorno). No importa nada del agente: el
paquete se carga recién con runpy, igual que con python -m. Importarlo no hace nada.
"""

import json
import os
import re
import runpy
import sys

_VIGILADOS = ("mcp", "pydantic_settings", "dotenv")
_salida = None


def _anotar(evento: str, dato: object = None) -> None:
    _salida.write(json.dumps([evento, dato]) + "\n")


def _es_env(ruta: object) -> bool:
    if not isinstance(ruta, str | bytes | os.PathLike):
        return False
    nombre = re.split(r"[\\/]", os.fsdecode(ruta))[-1]
    return nombre.lower().rstrip(". ").startswith(".env")


def _quien_agrega() -> str:
    marco = sys._getframe(2)
    while marco is not None:
        if marco.f_code.co_name == "instalar" and marco.f_code.co_filename.endswith("bloqueo_env.py"):
            return "bloqueo_env"
        marco = marco.f_back
    return "otra"


def _espiar(evento: str, argumentos: tuple) -> None:
    if evento == "sys.addaudithook":
        _anotar("auditoria", _quien_agrega())
    elif evento == "import" and argumentos[0].split(".")[0] in _VIGILADOS:
        _anotar("import", argumentos[0])
    elif evento == "open" and argumentos and _es_env(argumentos[0]):
        _anotar("open_env")


if __name__ == "__main__":
    # Abierto antes de la auditoría y durante todo el proceso: escribir en él no genera eventos.
    _salida = open(os.environ["ESPIA_SALIDA"], "w", encoding="utf-8", buffering=1)  # noqa: SIM115
    sys.addaudithook(_espiar)
    runpy.run_module("agente.servidor_mcp", run_name="__main__", alter_sys=True)
