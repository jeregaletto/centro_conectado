package com.centroconectado.api.ia;

import java.util.List;

import com.centroconectado.api.ia.ProveedorIaException.Motivo;

/** Se usa cuando no hay GEMINI_API_KEY: cualquier llamada falla con NO_CONFIGURADO, sin tocar la red. */
public class ProveedorEmbeddingsNoConfigurado implements ProveedorEmbeddings {

    private final String modelo;

    public ProveedorEmbeddingsNoConfigurado(String modelo) {
        this.modelo = modelo;
    }

    @Override
    public String modelo() {
        return modelo;
    }

    @Override
    public List<float[]> vectorizarDocumentos(String titulo, List<String> textos) {
        throw new ProveedorIaException(Motivo.NO_CONFIGURADO);
    }

    @Override
    public float[] vectorizarConsulta(String texto) {
        throw new ProveedorIaException(Motivo.NO_CONFIGURADO);
    }
}
