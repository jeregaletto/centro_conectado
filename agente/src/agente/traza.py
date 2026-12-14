"""Traza de cada pregunta al agente: solo metadatos.

Ids internos, códigos de resultado, modelo, tokens, latencias, similitudes y cantidades. Ningún campo guarda texto:
ni la pregunta, ni las consultas que propone el modelo, ni los fragmentos, ni la respuesta, ni el JWT. Hoy va al
log; las trazas de Langfuse van a salir de este mismo objeto.
"""

from __future__ import annotations

import json
import logging
import uuid
from dataclasses import asdict, dataclass, field
from typing import Any

log = logging.getLogger("agente.traza")


@dataclass
class BusquedaTraza:
    numero: int
    # LITERAL (la primera, con la pregunta tal cual) o MODELO (propuesta por el modelo).
    origen: str
    # CON_CONTEXTO, SIN_CONTEXTO, LIMITE, HTTP_400, TIMEOUT...
    resultado: str = "ERROR"
    caracteres: int = 0
    fragmentos: int = 0
    similitudes: list[float] = field(default_factory=list)
    documentos: list[int] = field(default_factory=list)
    retry_after: int | None = None
    ms: int = 0


@dataclass
class Traza:
    caracteres: int
    tope_busquedas: int
    id: str = field(default_factory=lambda: uuid.uuid4().hex)
    resultado: str = "ERROR"
    parcial: bool = False
    busquedas: list[BusquedaTraza] = field(default_factory=list)
    repetidas: int = 0
    rechazadas_por_tope: int = 0
    llamadas_modelo: int = 0
    modelos: list[str] = field(default_factory=list)
    tokens_entrada: int = 0
    tokens_salida: int = 0
    fuentes: int = 0
    retry_after: int | None = None
    retry_after_valido: bool | None = None
    ms: int = 0

    def como_dict(self) -> dict[str, Any]:
        return asdict(self)


def registrar_en_log(traza: Traza) -> None:
    log.info("Pregunta al agente: %s", json.dumps(traza.como_dict(), ensure_ascii=False, separators=(",", ":")))
