package com.centroconectado.api.ia;

import java.util.List;

import com.centroconectado.api.ia.ProveedorIaException.Motivo;

/** Sin modelo de lenguaje configurado: falla sin tocar la red y el asistente responde 503. */
public class ProveedorLlmNoConfigurado implements ProveedorLlm {

    @Override
    public RespuestaLlm responder(String pregunta, List<FragmentoDeContexto> contexto) {
        throw new ProveedorIaException(Motivo.NO_CONFIGURADO);
    }
}
