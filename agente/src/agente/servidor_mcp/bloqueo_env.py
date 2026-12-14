"""Bloqueo de archivos .env en el proceso del servidor MCP.

El SDK de MCP trae FastMCP, cuya configuración (pydantic-settings) lee un .env de la carpeta de arranque apenas se crea.
Este servidor no usa FastMCP, pero el hook de .env del repo solo cubre las herramientas de Claude, no el código que lee
un archivo por su cuenta. Por eso el proceso instala, antes de importar el SDK, una auditoría de Python que corta
cualquier apertura de un archivo llamado .env o .env.<algo>, venga de quien venga, con PermissionError.

Solo biblioteca estándar: este módulo se importa antes que todo lo demás.
"""

from __future__ import annotations

import os
import re
import sys

MENSAJE = "Este proceso no abre archivos .env: la configuración llega solo por variables de entorno."

# .env, .env.local, .env-prod, .env_x y .env:flujo (flujos de NTFS). Sin distinguir mayúsculas, como Windows.
_NOMBRE_ENV = re.compile(r"\.env(?:[.\-_:].*)?", re.IGNORECASE | re.DOTALL)

_instalado = False


def es_env(ruta: object) -> bool:
    """Si la ruta apunta, por su nombre, a un archivo .env. Un descriptor numérico no tiene nombre: no lo es."""
    if isinstance(ruta, int):
        return False
    try:
        texto = os.fsdecode(ruta)  # type: ignore[arg-type]
    except TypeError:
        return False
    nombre = re.split(r"[\\/]", texto)[-1]
    # Windows ignora los puntos y espacios del final: ".env. " abre .env.
    return bool(_NOMBRE_ENV.fullmatch(nombre.rstrip(". ")))


def _auditar(evento: str, argumentos: tuple[object, ...]) -> None:
    if evento == "open" and argumentos and es_env(argumentos[0]):
        raise PermissionError(MENSAJE)


def instalar() -> None:
    """Instala la auditoría una sola vez. No se puede desinstalar: dura lo que dura el proceso."""
    global _instalado
    if not _instalado:
        sys.addaudithook(_auditar)
        _instalado = True


def instalado() -> bool:
    return _instalado
