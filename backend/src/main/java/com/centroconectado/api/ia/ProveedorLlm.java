package com.centroconectado.api.ia;

import java.util.List;

/**
 * Modelo de lenguaje que redacta la respuesta. Recibe solo fragmentos que el usuario ya puede ver (filtrados por
 * permisos en el SQL y por el umbral de similitud) y devuelve qué fragmentos usó; esas citas se validan después
 * contra el contexto enviado, así que el modelo no puede agregar fuentes por su cuenta.
 */
public interface ProveedorLlm {

    /**
     * @throws ProveedorIaException si el proveedor no está configurado, se agota la cuota o falla la red
     */
    RespuestaLlm responder(String pregunta, List<FragmentoDeContexto> contexto);
}
