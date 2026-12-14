"""Escribe requirements-dev.txt con versiones exactas y los hashes de todos los archivos que PyPI publica para cada
versión, para instalar con --require-hashes en Windows y en Linux (CI).

Las versiones salen de una resolución de pip (su reporte JSON): este script no elige versiones. Lo que hace:

1. Lee las dependencias directas de pyproject.toml (las del proyecto, todos los extras y las de build).
2. Para cada sistema (Windows, Linux y macOS, con CPython 3.12) recorre las dependencias de cada versión fijada,
   con los marcadores de ese sistema, y falla si falta un paquete o si la versión fijada no cumple lo pedido.
3. Marca con sys_platform los paquetes que no hacen falta en todos los sistemas (por ejemplo pywin32).
4. Falla si una versión no tiene una rueda instalable en Windows x64 o en Linux x86_64 (el CI no compila).
5. Toma los sha256 de la API JSON de PyPI (https://pypi.org/pypi/<paquete>/<versión>/json), por HTTPS verificado.

Uso, desde agente/ y con el venv activo:

    python -m pip install --dry-run --ignore-installed --report reporte.json -r requirements-dev.txt <cambios>
    python -I scripts/fijar_dependencias.py reporte.json requirements-dev.txt

Después: instalar con --require-hashes en un venv limpio, correr los tests y dejar que el CI lo confirme en Linux.
"""

from __future__ import annotations

import json
import sys
import tomllib
import urllib.request
from pathlib import Path

from packaging.markers import default_environment
from packaging.requirements import Requirement
from packaging.tags import compatible_tags, cpython_tags
from packaging.utils import canonicalize_name, parse_wheel_filename

PYPI = "https://pypi.org/pypi"

_BASE = {
    "implementation_name": "cpython",
    "platform_python_implementation": "CPython",
    "python_version": "3.12",
    "python_full_version": "3.12.0",
    "implementation_version": "3.12.0",
}
SISTEMAS = {
    "win32": {**_BASE, "sys_platform": "win32", "platform_system": "Windows", "os_name": "nt", "platform_machine": "AMD64"},
    "linux": {**_BASE, "sys_platform": "linux", "platform_system": "Linux", "os_name": "posix", "platform_machine": "x86_64"},
    "darwin": {**_BASE, "sys_platform": "darwin", "platform_system": "Darwin", "os_name": "posix", "platform_machine": "arm64"},
}
_MANYLINUX = [f"manylinux_2_{m}_x86_64" for m in range(39, 16, -1)] + ["manylinux2014_x86_64", "linux_x86_64"]
ETIQUETAS = {
    "win32": set(cpython_tags((3, 12), ["cp312"], ["win_amd64"])) | set(compatible_tags((3, 12), "cp312", ["win_amd64"])),
    "linux": set(cpython_tags((3, 12), ["cp312"], _MANYLINUX)) | set(compatible_tags((3, 12), "cp312", _MANYLINUX)),
}


def json_pypi(ruta: str) -> dict:
    with urllib.request.urlopen(f"{PYPI}/{ruta}/json", timeout=60) as r:
        return json.load(r)


def directas(pyproject: Path) -> list[Requirement]:
    datos = tomllib.loads(pyproject.read_text(encoding="utf-8"))
    proyecto = datos["project"]
    textos = list(proyecto.get("dependencies", []))
    for extra in proyecto.get("optional-dependencies", {}).values():
        textos += extra
    textos += datos["build-system"]["requires"]
    return [Requirement(t) for t in textos]


def main() -> None:
    reporte = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    fijadas = {
        canonicalize_name(i["metadata"]["name"]): (i["metadata"]["name"], i["metadata"]["version"])
        for i in reporte["install"]
    }
    info = {nombre: json_pypi(f"{n}/{v}") for nombre, (n, v) in fijadas.items()}

    sistemas_de: dict[str, set[str]] = {nombre: set() for nombre in fijadas}
    errores: list[str] = []
    for sistema, entorno_base in SISTEMAS.items():
        pendientes = [(r, "") for r in directas(Path("pyproject.toml"))]
        vistos: set[tuple[str, str]] = set()
        while pendientes:
            req, extra_padre = pendientes.pop()
            entorno = {**default_environment(), **entorno_base, "extra": extra_padre}
            if req.marker is not None and not req.marker.evaluate(entorno):
                continue
            nombre = canonicalize_name(req.name)
            if nombre not in fijadas:
                errores.append(f"{sistema}: falta {req} en la resolución")
                continue
            version = fijadas[nombre][1]
            if not req.specifier.contains(version, prereleases=True):
                errores.append(f"{sistema}: {nombre}=={version} no cumple {req}")
            sistemas_de[nombre].add(sistema)
            for extra in sorted(req.extras) or [""]:
                if (nombre, extra) in vistos:
                    continue
                vistos.add((nombre, extra))
                for texto in info[nombre]["info"].get("requires_dist") or []:
                    pendientes.append((Requirement(texto), extra))

    lineas = [
        "# Generado con scripts/fijar_dependencias.py: no editar a mano (ver su docstring para actualizar).",
        "# Versiones exactas y los sha256 de todos los archivos que PyPI publica para cada una, tomados de su API JSON.",
        "# Instalar con: python -m pip install --require-hashes -r requirements-dev.txt",
    ]
    for nombre in sorted(fijadas):
        original, version = fijadas[nombre]
        sistemas = sistemas_de[nombre]
        if not sistemas:
            errores.append(f"{nombre}=={version} está en la resolución pero no hace falta en ningún sistema")
            continue
        archivos = info[nombre]["urls"]
        if info[nombre]["info"].get("yanked"):
            errores.append(f"{nombre}=={version} está retirada (yanked) en PyPI")
        for sistema in sistemas & ETIQUETAS.keys():
            ruedas = [a["filename"] for a in archivos if a["filename"].endswith(".whl")]
            if not any(set(parse_wheel_filename(r)[3]) & ETIQUETAS[sistema] for r in ruedas):
                errores.append(f"{nombre}=={version} no tiene rueda para {sistema} (CPython 3.12, x64)")
        if sistemas == set(SISTEMAS):
            marcador = ""
        elif len(sistemas) == 1:
            marcador = f' ; sys_platform == "{next(iter(sistemas))}"'
        else:
            (falta,) = set(SISTEMAS) - sistemas
            marcador = f' ; sys_platform != "{falta}"'
        hashes = sorted({a["digests"]["sha256"] for a in archivos})
        lineas.append(f"{original}=={version}{marcador} \\")
        lineas += [f"    --hash=sha256:{h}" + (" \\" if i < len(hashes) - 1 else "") for i, h in enumerate(hashes)]

    if errores:
        sys.exit("No se escribe el archivo:\n- " + "\n- ".join(errores))
    Path(sys.argv[2]).write_text("\n".join(lineas) + "\n", encoding="utf-8", newline="\n")
    print(f"{len(fijadas)} paquetes en {sys.argv[2]}")


if __name__ == "__main__":
    main()
