package com.centroconectado.api.ia;

import java.util.List;
import java.util.Objects;

/**
 * Respuesta del modelo ya interpretada: si encontró la respuesta en el contexto, el texto y los ids de los
 * fragmentos que usó. Nada de esto se muestra sin validar: las citas se cruzan con el contexto enviado.
 */
public record RespuestaLlm(boolean encontrado, String respuesta, List<Long> fragmentosUsados) {

    public RespuestaLlm {
        fragmentosUsados = fragmentosUsados == null ? List.of()
                : fragmentosUsados.stream().filter(Objects::nonNull).toList();
    }
}
