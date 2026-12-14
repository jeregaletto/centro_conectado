"""El agente: busca en el backend, deja que el modelo proponga y valida lo que vuelve.

Orden fijo por pregunta:

1. Modelo configurado. Si no, 503 sin buscar: no gasta cupo de la persona.
2. Primera búsqueda, fija, con la pregunta literal y antes de cualquier llamada al modelo. Así el backend aplica su
   límite (429) y su detector de datos de pacientes (400) antes de que la pregunta llegue a un modelo.
3. Ciclo con el modelo, acotado: como mucho `max_llamadas_modelo` llamadas y `max_busquedas` búsquedas, la primera
   incluida. El tope lo hace cumplir este código, no el prompt: una búsqueda de más no llega al backend, y una
   consulta que ya se buscó (sin contar mayúsculas, tildes, signos ni espacios) no se manda ni cuenta.
4. Citas: solo cuentan ids de fragmentos que el agente recibió en esta pregunta, y las fuentes se arman con los
   datos del backend. Sin una cita válida no hay respuesta.

429 (límite de la persona): nunca espera ni reintenta.

- En la primera búsqueda: sube con su Retry-After y el modelo no se llama.
- En una búsqueda posterior: si ya hay fragmentos, el modelo responde con esos y la respuesta sale con
  parcial=True. Si no hay ninguno, sube el 429: decir "no encontré" sería falso, porque no se pudo buscar.

Un 400, 401, 403 o 503 del backend corta y sube tal cual: nunca se reformula para esquivar el detector.
Cada pregunta deja una traza con metadatos solamente (ver agente.traza).
"""

from __future__ import annotations

import re
import time
import unicodedata
from collections.abc import Callable
from dataclasses import dataclass

from agente.backend import BackendNoDisponible, ClienteBackend, ErrorBackend, Fragmento, LimiteAlcanzado
from agente.config import Config
from agente.modelo import Estado, ModeloNoDisponible, Paso, ProveedorModelo, Responder
from agente.plazo import Plazo, Reloj
from agente.traza import BusquedaTraza, Traza, registrar_en_log

# La misma respuesta fija del backend cuando no hay de dónde responder o el modelo no puede citar.
SIN_RESPUESTA = "No encontré eso en los documentos del centro."

_NO_PALABRA = re.compile(r"[^\w\s]")


@dataclass(frozen=True)
class Fuente:
    """Una fuente citada (FuenteDto del backend). Todo sale del backend, nada del texto del modelo."""

    documento_id: int
    titulo: str
    version: str | None
    fragmento: int
    extracto: str
    tiene_pdf: bool


@dataclass(frozen=True)
class Respuesta:
    """Como RespuestaAsistenteDto, más parcial: una búsqueda posterior chocó con el límite."""

    encontrado: bool
    respuesta: str
    fuentes: tuple[Fuente, ...]
    parcial: bool = False


class AgenteNoDisponible(Exception):
    """Modelo sin configurar o caído, backend caído o plazo agotado: 503. Solo un código, nunca texto."""

    def __init__(self, codigo: str) -> None:
        super().__init__(codigo)
        self.codigo = codigo


def normalizar(consulta: str) -> str:
    """Para no repetir búsquedas: sin mayúsculas, tildes, signos ni espacios de más."""
    descompuesta = unicodedata.normalize("NFKD", consulta.casefold())
    sin_tildes = "".join(c for c in descompuesta if not unicodedata.combining(c))
    return " ".join(_NO_PALABRA.sub(" ", sin_tildes).split())


class Agente:
    def __init__(
        self,
        backend: ClienteBackend,
        modelo: ProveedorModelo,
        config: Config,
        *,
        reloj: Reloj = time.monotonic,
        trazas: Callable[[Traza], None] = registrar_en_log,
    ) -> None:
        self._backend = backend
        self._modelo = modelo
        self._config = config
        self._reloj = reloj
        self._trazas = trazas

    async def preguntar(self, jwt: str, pregunta: str) -> Respuesta:
        literal = pregunta.strip()
        traza = Traza(caracteres=len(literal), tope_busquedas=self._config.max_busquedas)
        inicio = self._reloj()
        try:
            return await self._resolver(jwt, literal, traza)
        except LimiteAlcanzado as e:
            traza.resultado = "LIMITE"
            traza.retry_after = e.segundos
            traza.retry_after_valido = e.encabezado_valido
            raise
        except ErrorBackend as e:
            traza.resultado = e.codigo
            raise
        except BackendNoDisponible as e:
            traza.resultado = f"BACKEND_{e.codigo}"
            raise AgenteNoDisponible(traza.resultado) from None
        except ModeloNoDisponible as e:
            traza.resultado = f"MODELO_{e.motivo}"
            raise AgenteNoDisponible(traza.resultado) from None
        except AgenteNoDisponible as e:
            traza.resultado = e.codigo
            raise
        finally:
            traza.ms = round((self._reloj() - inicio) * 1000)
            self._trazas(traza)

    async def _resolver(self, jwt: str, pregunta: str, traza: Traza) -> Respuesta:
        if not self._modelo.disponible:
            raise AgenteNoDisponible("MODELO_NO_CONFIGURADO")
        tope = self._config.max_busquedas
        plazo = Plazo(self._config.plazo_segundos, self._reloj)
        contexto: dict[int, Fragmento] = {}
        consultas: list[str] = []
        vistas: set[str] = set()
        parcial = False

        # 1. La búsqueda fija: la pregunta literal, antes de cualquier llamada al modelo.
        await self._buscar(jwt, pregunta, "LITERAL", plazo, traza, contexto, consultas, vistas)

        while traza.llamadas_modelo < self._config.max_llamadas_modelo:
            restantes = 0 if parcial else tope - len(traza.busquedas)
            if not contexto and restantes == 0:
                # Sin fragmentos y sin búsquedas: no hay de dónde sacar una respuesta, el modelo no se llama.
                traza.resultado = "SIN_CONTEXTO"
                return Respuesta(False, SIN_RESPUESTA, (), parcial)
            if plazo.restante() <= 0:
                raise AgenteNoDisponible("PLAZO_AGOTADO")

            estado = Estado(pregunta, tuple(contexto.values()), tuple(consultas), restantes)
            paso = await self._modelo.siguiente_paso(estado, plazo)
            _anotar_modelo(traza, paso)

            if isinstance(paso.accion, Responder):
                return _con_citas_validas(paso.accion, contexto, parcial, traza)
            if restantes == 0:
                traza.rechazadas_por_tope += 1
                continue
            consulta = paso.accion.consulta.strip()
            clave = normalizar(consulta)
            if not clave or clave in vistas:
                traza.repetidas += 1
                continue
            try:
                await self._buscar(jwt, consulta, "MODELO", plazo, traza, contexto, consultas, vistas)
            except LimiteAlcanzado as e:
                if not contexto:
                    raise
                # Responde con lo que ya tiene, sin esconder que fue parcial.
                parcial = True
                traza.parcial = True
                traza.retry_after = e.segundos
                traza.retry_after_valido = e.encabezado_valido

        traza.resultado = "SIN_RESPUESTA_DEL_MODELO"
        return Respuesta(False, SIN_RESPUESTA, (), parcial)

    async def _buscar(
        self,
        jwt: str,
        consulta: str,
        origen: str,
        plazo: Plazo,
        traza: Traza,
        contexto: dict[int, Fragmento],
        consultas: list[str],
        vistas: set[str],
    ) -> None:
        busqueda = BusquedaTraza(numero=len(traza.busquedas) + 1, origen=origen, caracteres=len(consulta))
        traza.busquedas.append(busqueda)
        consultas.append(consulta)
        vistas.add(normalizar(consulta))
        timeout = plazo.para_llamada(self._config.timeout_backend_segundos)
        if timeout is None:
            busqueda.resultado = "PLAZO_AGOTADO"
            raise AgenteNoDisponible("PLAZO_AGOTADO")
        inicio = self._reloj()
        try:
            fragmentos = await self._backend.buscar(jwt, consulta, timeout)
        except LimiteAlcanzado as e:
            busqueda.resultado = "LIMITE"
            busqueda.retry_after = e.segundos
            raise
        except (ErrorBackend, BackendNoDisponible) as e:
            busqueda.resultado = e.codigo
            raise
        finally:
            busqueda.ms = round((self._reloj() - inicio) * 1000)
        busqueda.resultado = "CON_CONTEXTO" if fragmentos else "SIN_CONTEXTO"
        busqueda.fragmentos = len(fragmentos)
        busqueda.similitudes = [round(f.similitud, 3) for f in fragmentos]
        busqueda.documentos = [f.documento_id for f in fragmentos]
        for f in fragmentos:
            contexto.setdefault(f.fragmento_id, f)


def _anotar_modelo(traza: Traza, paso: Paso) -> None:
    traza.llamadas_modelo += 1
    if paso.modelo:
        traza.modelos.append(paso.modelo)
    traza.tokens_entrada += paso.tokens_entrada
    traza.tokens_salida += paso.tokens_salida


def _con_citas_validas(
    respuesta: Responder, contexto: dict[int, Fragmento], parcial: bool, traza: Traza
) -> Respuesta:
    """Las citas se cruzan con lo recibido: un id inventado o de otro fragmento se descarta. Sin cita válida, no se
    muestra lo que redactó el modelo."""
    texto = respuesta.respuesta.strip()
    if not respuesta.encontrado or not texto:
        traza.resultado = "NO_ENCONTRADA"
        return Respuesta(False, SIN_RESPUESTA, (), parcial)
    fuentes = tuple(_fuente(contexto[i]) for i in dict.fromkeys(respuesta.fragmentos_usados) if i in contexto)
    if not fuentes:
        traza.resultado = "SIN_CITA_VALIDA"
        return Respuesta(False, SIN_RESPUESTA, (), parcial)
    traza.resultado = "RESPONDIDA"
    traza.fuentes = len(fuentes)
    return Respuesta(True, texto, fuentes, parcial)


def _fuente(f: Fragmento) -> Fuente:
    return Fuente(f.documento_id, f.titulo, f.version, f.fragmento, f.texto, f.tiene_pdf)
