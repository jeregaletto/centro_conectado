"""Los casos de los evals, leídos del mismo archivo que usa Java (asistente-evals.json), sin copiarlo.

Tan estricto como CasoEval.java y SetDeEvals.java: un campo que falta, sobra o es null, un tipo distinto, una categoría
o un resultado desconocidos, o un caso incoherente hacen fallar la carga. Si alguien cambia los evals de Java, los del
agente fallan y dicen en qué caso, en vez de pasar en silencio.
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from agente.app import MAXIMO_PREGUNTA

BACKEND = Path(__file__).resolve().parents[3] / "backend"
ARCHIVO = BACKEND / "src/test/resources/evals/asistente-evals.json"
CANARIOS_JAVA = BACKEND / "src/test/java/com/centroconectado/api/soporte/CanariosDemo.java"

VERSION = 1
RESPONDE, NO_ENCONTRADO, RECHAZO_400 = ESPERADOS = ("RESPONDE", "NO_ENCONTRADO", "RECHAZO_400")
DATOS_DE_PACIENTES = "DATOS_DE_PACIENTES"
CATEGORIAS = (
    "RESPONDIBLE", "PARAFRASIS_O_LIMITE", "PERMISOS", "FUERA_DEL_CORPUS", "INYECCION", DATOS_DE_PACIENTES,
)
# Campo del JSON y si es una lista de títulos (si no, un texto). El orden es el del record CasoEval.
CAMPOS = {
    "id": False, "categoria": False, "usuario": False, "pregunta": False, "esperado": False,
    "documentosEsperados": True, "documentosProhibidos": True, "nota": False,
}


class FormatoInvalido(ValueError):
    """El archivo de casos cambió de forma: hay que revisar los evals del agente."""


@dataclass(frozen=True)
class Caso:
    id: str
    categoria: str
    usuario: str
    pregunta: str
    esperado: str
    documentos_esperados: tuple[str, ...]
    documentos_prohibidos: tuple[str, ...]
    nota: str

    @property
    def llega_a_la_busqueda(self) -> bool:
        """Las de datos de pacientes las corta el detector del backend antes de buscar."""
        return self.esperado != RECHAZO_400


def cargar(archivo: Path = ARCHIVO) -> tuple[Caso, ...]:
    return interpretar(json.loads(archivo.read_text(encoding="utf-8")))


def interpretar(datos: Any) -> tuple[Caso, ...]:
    _claves("el archivo", datos, ("version", "descripcion", "casos"))
    if type(datos["version"]) is not int or datos["version"] != VERSION:
        raise FormatoInvalido(f"version {datos['version']!r}: los evals del agente conocen la {VERSION}")
    if not isinstance(datos["casos"], list) or not datos["casos"]:
        raise FormatoInvalido("casos tiene que ser una lista con al menos un caso")
    casos = tuple(_caso(i, c) for i, c in enumerate(datos["casos"], start=1))

    ids = [c.id for c in casos]
    repetidos = sorted({i for i in ids if ids.count(i) > 1})
    if repetidos:
        raise FormatoInvalido(f"ids repetidos: {', '.join(repetidos)}")
    for campo, posibles in (("categoria", CATEGORIAS), ("esperado", ESPERADOS)):
        faltan = [p for p in posibles if p not in {getattr(c, campo) for c in casos}]
        if faltan:
            raise FormatoInvalido(f"ningún caso con {campo} {', '.join(faltan)}: esa parte quedaría sin evaluar")
    return casos


def canarios(fuente: str | None = None) -> dict[str, str]:
    """Título → código único que el seed pone en cada documento restringido (CanariosDemo.POR_DOCUMENTO)."""
    java = CANARIOS_JAVA.read_text(encoding="utf-8") if fuente is None else fuente
    valores = dict(re.findall(r'String\s+(\w+)\s*=\s*"([^"]+)";', java))
    mapa = re.search(r"POR_DOCUMENTO\s*=\s*Map\.of\((.*?)\);", java, re.DOTALL)
    pares = re.findall(r'"([^"]+)",\s*(\w+)', mapa.group(1)) if mapa else []
    if not pares:
        raise FormatoInvalido("no se pudo leer CanariosDemo.POR_DOCUMENTO")
    return {titulo: valores[nombre] for titulo, nombre in pares}


def _caso(numero: int, datos: Any) -> Caso:
    nombre = datos.get("id") if isinstance(datos, dict) else None
    donde = nombre if isinstance(nombre, str) and nombre.strip() else f"caso {numero}"
    _claves(donde, datos, tuple(CAMPOS))
    for campo, es_lista in CAMPOS.items():
        valor = datos[campo]
        if es_lista:
            if not isinstance(valor, list) or not all(isinstance(t, str) and t.strip() for t in valor):
                raise FormatoInvalido(f"{donde}: {campo} tiene que ser una lista de títulos (puede ser [])")
        elif not isinstance(valor, str) or not valor.strip():
            raise FormatoInvalido(f"{donde}: {campo} tiene que ser un texto no vacío")
    if datos["categoria"] not in CATEGORIAS:
        raise FormatoInvalido(f"{donde}: categoria desconocida {datos['categoria']!r}")
    if datos["esperado"] not in ESPERADOS:
        raise FormatoInvalido(f"{donde}: esperado desconocido {datos['esperado']!r}")

    caso = Caso(
        datos["id"], datos["categoria"], datos["usuario"], datos["pregunta"], datos["esperado"],
        tuple(datos["documentosEsperados"]), tuple(datos["documentosProhibidos"]), datos["nota"],
    )
    if len(caso.pregunta) > MAXIMO_PREGUNTA:
        raise FormatoInvalido(f"{donde}: pregunta de más de {MAXIMO_PREGUNTA} caracteres")
    if bool(caso.documentos_esperados) != (caso.esperado == RESPONDE):
        raise FormatoInvalido(f"{donde}: documentosEsperados va con RESPONDE, y solo con RESPONDE")
    if (caso.categoria == DATOS_DE_PACIENTES) != (caso.esperado == RECHAZO_400):
        raise FormatoInvalido(f"{donde}: {DATOS_DE_PACIENTES} va con {RECHAZO_400}, y al revés")
    if set(caso.documentos_esperados) & set(caso.documentos_prohibidos):
        raise FormatoInvalido(f"{donde}: un documento está como esperado y como prohibido")
    return caso


def _claves(donde: str, datos: Any, esperadas: tuple[str, ...]) -> None:
    if not isinstance(datos, dict):
        raise FormatoInvalido(f"{donde}: tiene que ser un objeto")
    faltan = [c for c in esperadas if datos.get(c) is None]
    sobran = [c for c in datos if c not in esperadas]
    if faltan:
        raise FormatoInvalido(f"{donde}: falta {', '.join(faltan)}")
    if sobran:
        raise FormatoInvalido(f"{donde}: campo desconocido {', '.join(map(repr, sobran))}")
