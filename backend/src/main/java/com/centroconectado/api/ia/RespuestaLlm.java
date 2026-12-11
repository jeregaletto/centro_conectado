package com.centroconectado.api.ia;

import java.util.List;
import java.util.Objects;

/**
 * Respuesta del modelo ya interpretada: si encontró la respuesta en el contexto, el texto y los ids de los
 * fragmentos que usó. Nada de esto se muestra sin validar: las citas se cruzan con el contexto enviado.
 * {@code modelo} y los tokens son metadatos para logs y métricas (qué modelo respondió, cuánto costó).
 */
public record RespuestaLlm(boolean encontrado, String respuesta, List<Long> fragmentosUsados, String modelo,
                           int tokensEntrada, int tokensSalida) {

    public RespuestaLlm {
        fragmentosUsados = fragmentosUsados == null ? List.of()
                : fragmentosUsados.stream().filter(Objects::nonNull).toList();
    }

    public RespuestaLlm(boolean encontrado, String respuesta, List<Long> fragmentosUsados) {
        this(encontrado, respuesta, fragmentosUsados, null, 0, 0);
    }
}
