"""El contrato con el backend, leído de las fuentes de Java: si cambia un DTO, una ruta o un mensaje del lado de
Spring, este test falla hasta que el agente (y el backend simulado) cambien igual."""

from __future__ import annotations

import re
from pathlib import Path

from agente import agente as nucleo
from agente import app, backend
from agente.agente import Fuente, Respuesta
from agente.servidor_mcp.servidor import ESQUEMA_SALIDA
from tests.soporte import backend_simulado
from tests.soporte.guion import fragmento

JAVA = Path(__file__).resolve().parents[2] / "backend/src/main/java/com/centroconectado/api"


def fuente_java(relativa: str) -> str:
    return (JAVA / relativa).read_text(encoding="utf-8")


def componentes(relativa: str, record: str) -> list[str]:
    """Los nombres de los componentes de un record de Java, en orden (ignora anotaciones y genéricos)."""
    texto = fuente_java(relativa)
    inicio = re.search(rf"record\s+{record}\s*\(", texto).end()
    profundidad, actual, partes = 0, "", []
    for c in texto[inicio:]:
        if c in "(<":
            profundidad += 1
        elif c in ")>":
            if profundidad == 0:
                partes.append(actual)
                break
            profundidad -= 1
        elif c == "," and profundidad == 0:
            partes.append(actual)
            actual = ""
            continue
        actual += c
    return [re.findall(r"\w+", parte)[-1] for parte in partes]


def constante(relativa: str, nombre: str) -> str:
    """El valor de una constante String de Java, uniendo literales concatenados con +."""
    texto = fuente_java(relativa)
    declaracion = re.search(rf"\b{nombre}\s*=\s*((?:\"(?:[^\"\\]|\\.)*\"\s*\+?\s*)+);", texto).group(1)
    return "".join(re.findall(r"\"((?:[^\"\\]|\\.)*)\"", declaracion))


def literal_en(relativa: str, valor: str) -> bool:
    return f'"{valor}"' in fuente_java(relativa)


def test_fragmento_dto_tiene_los_campos_que_lee_el_agente():
    esperados = componentes("biblioteca/dto/FragmentoDto.java", "FragmentoDto")
    assert list(fragmento(1)) == esperados
    assert list(backend_simulado.buscar("heladera vacunas", 0.0, 5)[0]) == esperados


def test_la_respuesta_es_la_de_preguntar_mas_parcial():
    campos = componentes("biblioteca/dto/RespuestaAsistenteDto.java", "RespuestaAsistenteDto")
    respuesta = app.respuesta_json(Respuesta(True, "x", (), False))
    assert list(respuesta) == [*campos, "parcial"]


def test_las_fuentes_son_fuente_dto():
    campos = componentes("biblioteca/dto/FuenteDto.java", "FuenteDto")
    assert list(app.fuente_json(Fuente(1, "t", "v", 1, "e", False))) == campos


def test_el_esquema_de_salida_del_mcp_es_la_respuesta_del_agente():
    # El outputSchema es estricto (additionalProperties: false): un campo nuevo en Java tiene que llegar acá también.
    respuesta = componentes("biblioteca/dto/RespuestaAsistenteDto.java", "RespuestaAsistenteDto")
    fuente = componentes("biblioteca/dto/FuenteDto.java", "FuenteDto")
    assert list(ESQUEMA_SALIDA["properties"]) == ESQUEMA_SALIDA["required"] == [*respuesta, "parcial"]
    items = ESQUEMA_SALIDA["properties"]["fuentes"]["items"]
    assert list(items["properties"]) == items["required"] == fuente


def test_los_errores_son_error_response():
    campos = componentes("common/exception/ErrorResponse.java", "ErrorResponse")
    assert list(app.error_json(400, "m", "/preguntar")) == campos


def test_la_ruta_de_fragmentos():
    controlador = fuente_java("biblioteca/asistente/AsistenteController.java")
    base = re.search(r'@RequestMapping\("([^"]+)"\)', controlador).group(1)
    assert '@PostMapping("/fragmentos")' in controlador
    assert backend.RUTA_FRAGMENTOS == base + "/fragmentos"


def test_validacion_de_la_pregunta():
    pregunta =fuente_java("biblioteca/dto/PreguntaRequest.java")
    assert re.search(r"MAXIMO\s*=\s*(\d+);", pregunta).group(1) == str(app.MAXIMO_PREGUNTA)
    assert literal_en("biblioteca/dto/PreguntaRequest.java", app.MENSAJE_PREGUNTA_VACIA)
    assert literal_en("biblioteca/dto/PreguntaRequest.java", app.MENSAJE_PREGUNTA_LARGA)
    assert literal_en("common/exception/GlobalExceptionHandler.java", app.MENSAJE_FORMATO)
    assert literal_en("common/exception/GlobalExceptionHandler.java", backend.MENSAJE_DATOS)


def test_mensajes_fijos_del_backend():
    assert constante("common/exception/AsistenteNoDisponibleException.java", "MENSAJE") == backend.MENSAJE_NO_DISPONIBLE
    assert constante("biblioteca/asistente/AsistenteService.java", "SIN_RESPUESTA") == nucleo.SIN_RESPUESTA
    assert literal_en("biblioteca/asistente/LimiteConsultas.java", backend.MENSAJE_LIMITE)
    assert literal_en("security/RestAuthenticationEntryPoint.java", backend.MENSAJE_SESION)
    assert literal_en("security/RestAccessDeniedHandler.java", backend.MENSAJE_PERMISO)


def test_el_mensaje_del_detector():
    detector = constante("biblioteca/asistente/DetectorDatosPersonales.java", "MENSAJE")
    assert detector == backend.MENSAJE_DETECTOR
    assert backend_simulado.MENSAJE_DETECTOR is backend.MENSAJE_DETECTOR
