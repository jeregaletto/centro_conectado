"""Arranca el agente: python -m agente.

Escucha en AGENTE_HOST:AGENTE_PUERTO (127.0.0.1:8090 por defecto). El resto de la configuración, en agente.config.
Con una configuración inválida (por ejemplo una GEMINI_API_KEY con caracteres de control) no arranca: sale con código
2 y un mensaje que nunca incluye el valor.
"""

from __future__ import annotations

import logging
import os
import sys

import uvicorn

from agente.app import crear_app
from agente.config import Config, ConfigInvalida

log = logging.getLogger(__name__)

CODIGO_CONFIG_INVALIDA = 2


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s : %(message)s")
    # httpx loguea cada pedido con su URL: no trae texto, pero es ruido.
    logging.getLogger("httpx").setLevel(logging.WARNING)
    try:
        config = Config.desde_entorno()
    except ConfigInvalida as e:
        log.error("El agente no arranca: %s", e)
        sys.exit(CODIGO_CONFIG_INVALIDA)
    if not config.gemini_api_key:
        log.warning(
            "GEMINI_API_KEY no está definida: el agente arranca, pero cada pregunta va a responder 503 "
            "(el modelo no está configurado)."
        )
    host = os.environ.get("AGENTE_HOST", "127.0.0.1")
    puerto = int(os.environ.get("AGENTE_PUERTO", "8090"))
    uvicorn.run(crear_app(config), host=host, port=puerto)


if __name__ == "__main__":
    main()
