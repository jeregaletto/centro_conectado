"""Arranca el agente: python -m agente.

Escucha en AGENTE_HOST:AGENTE_PUERTO (127.0.0.1:8090 por defecto). El resto de la configuración, en agente.config.
"""

from __future__ import annotations

import logging
import os

import uvicorn

from agente.app import crear_app
from agente.config import Config


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s : %(message)s")
    # httpx loguea cada pedido con su URL: no trae texto, pero es ruido.
    logging.getLogger("httpx").setLevel(logging.WARNING)
    config = Config.desde_entorno()
    host = os.environ.get("AGENTE_HOST", "127.0.0.1")
    puerto = int(os.environ.get("AGENTE_PUERTO", "8090"))
    uvicorn.run(crear_app(config), host=host, port=puerto)


if __name__ == "__main__":
    main()
