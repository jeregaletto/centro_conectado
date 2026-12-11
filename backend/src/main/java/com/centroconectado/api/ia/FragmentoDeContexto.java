package com.centroconectado.api.ia;

/** Un fragmento que se le pasa al modelo. {@code id} es lo que el modelo tiene que devolver para citarlo. */
public record FragmentoDeContexto(long id, String documento, String version, String texto) {
}
