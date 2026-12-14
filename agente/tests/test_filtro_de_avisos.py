"""El filtro de avisos de pyproject.toml tapa solo el aviso de Starlette sobre httpx: cualquier otro sigue visible."""

from __future__ import annotations

import warnings

from starlette.exceptions import StarletteDeprecationWarning


def test_el_filtro_tapa_solo_el_aviso_de_httpx_en_el_cliente_de_pruebas():
    with warnings.catch_warnings(record=True) as avisos:
        # Sin simplefilter("always"): rigen los filtros que pytest cargó de pyproject.toml.
        warnings.warn(
            "Using `httpx` with `starlette.testclient` is deprecated; install `httpx2` instead.",
            StarletteDeprecationWarning,
        )
        warnings.warn("Otro aviso de Starlette", StarletteDeprecationWarning)
        warnings.warn("Using `httpx` with `starlette.testclient` is deprecated", DeprecationWarning)
    assert [str(a.message) for a in avisos] == [
        "Otro aviso de Starlette",
        "Using `httpx` with `starlette.testclient` is deprecated",
    ]
