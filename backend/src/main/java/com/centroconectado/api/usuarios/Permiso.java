package com.centroconectado.api.usuarios;

public enum Permiso {
    /** Publicar todo tipo de aviso y evento, para cualquier área o para todo el Centro (Dirección y Subgerencia). */
    PUBLICAR_GENERAL,
    /** Publicar novedades, urgentes, eventos y reuniones solo para el propio sector (referentes). */
    PUBLICAR_SECTOR,
    /** Moderar lo que publicaron otros: renovar y dar de baja avisos y eventos ajenos, ver todos los publicados. */
    MODERAR_AVISOS,
    /** Ver quién leyó un aviso. */
    VER_LECTURAS,
    /** ABM de tareas de puesto de cualquier sector. */
    GESTIONAR_TAREAS_GENERAL,
    /** ABM de tareas de puesto del propio sector. */
    GESTIONAR_TAREAS_SECTOR,
    /** Leer y responder el buzón. */
    GESTIONAR_BUZON,
    /** Publicar y renovar documentos de la biblioteca. */
    GESTIONAR_BIBLIOTECA,
    /** Alta, baja y cambio de rol de usuarios; asignar referentes. */
    GESTIONAR_USUARIOS,
    /** Ver pedidos de todos los sectores (tablero de dirección). */
    VER_TODOS_LOS_PEDIDOS
}
