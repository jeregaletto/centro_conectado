package com.centroconectado.api.agenda;

/** Filtro de la Agenda. Lo aplica el backend: el frontend solo elige cuál pide. */
public enum AlcanceAgenda {
    /** Lo dirigido a mi área (y al equipo de gestión, si soy parte). Es el filtro por defecto. */
    SECTOR,
    /** Lo general del Centro más lo de mi área. */
    CENTRO
}
