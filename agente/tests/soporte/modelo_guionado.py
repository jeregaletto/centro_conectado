"""Modelo determinista para la simulación de punta a punta (no llama a nada).

Mientras queden búsquedas y solo se haya hecho la literal, pide una con otras palabras (sinónimos fijos o
"procedimiento: ..."). Después responde citando hasta 3 de los fragmentos que tiene, o "no está" si no hay.
"""

from __future__ import annotations

import re

from agente.modelo import Buscar, Estado, Paso, Responder
from agente.plazo import Plazo

NOMBRE = "guionado-v1"

SINONIMOS = {"heladera": "temperatura rango", "licencia": "vacaciones"}


class ModeloGuionado:
    def __init__(self) -> None:
        self.llamadas = 0

    @property
    def disponible(self) -> bool:
        return True

    async def siguiente_paso(self, estado: Estado, plazo: Plazo) -> Paso:
        self.llamadas += 1
        if estado.busquedas_restantes > 0 and len(estado.consultas_hechas) == 1:
            return Paso(Buscar(reformular(estado.pregunta)), NOMBRE, 150, 20)
        if not estado.fragmentos:
            return Paso(Responder(False, "No está en los documentos.", ()), NOMBRE, 150, 20)
        ids = tuple(f.fragmento_id for f in estado.fragmentos[:3])
        texto = f"Respuesta simulada con {len(ids)} fragmento(s) de la biblioteca."
        return Paso(Responder(True, texto, ids), NOMBRE, 300, 40)


def reformular(pregunta: str) -> str:
    for palabra, otra in SINONIMOS.items():
        patron = re.compile(rf"\b{palabra}\b", re.IGNORECASE)
        if patron.search(pregunta):
            return patron.sub(otra, pregunta)
    return f"procedimiento: {pregunta}"
