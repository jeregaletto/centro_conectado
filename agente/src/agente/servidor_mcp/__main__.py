"""Arranca el servidor MCP por stdio: python -m agente.servidor_mcp

El orden importa: primero el bloqueo de .env y después el servidor, que importa el SDK. Si se invierte, el bloqueo
queda sin efecto; tests/test_bloqueo_env.py lo controla en un proceso aparte.
"""

from agente.servidor_mcp import bloqueo_env

bloqueo_env.instalar()

from agente.servidor_mcp.servidor import main  # noqa: E402 - después del bloqueo, a propósito.

if __name__ == "__main__":
    main()
