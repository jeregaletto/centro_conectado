-- Paso 3, pantallas: Agenda (cambios de horario y reunión del equipo de gestión) y Equipo (a quién acudir).
-- SQL común a H2 y PostgreSQL. ATENEO no necesita migración: eventos.tipo es VARCHAR(20) sin CHECK.

-- Día desde el que rige un cambio de horario. Obligatorio solo para CAMBIO_HORARIO (lo valida el servicio):
-- la Agenda lo muestra ese día, derivado del aviso, sin copiar el aviso a la tabla de eventos.
ALTER TABLE avisos ADD COLUMN rige_desde DATE;

-- Evento solo para el equipo de gestión (referentes y Dirección), sin importar el área. Lo usa la reunión semanal.
ALTER TABLE eventos ADD COLUMN solo_referentes BOOLEAN DEFAULT FALSE NOT NULL;

-- A quién acudir: algunas filas no apuntan a un área fija.
--   area_propia: el área (y su referente) de quien consulta, la resuelve el backend.
--   destino:     texto del destino cuando no es un área (por ejemplo, el Buzón).
--   enlace:      ruta de la app para ir directo (por ejemplo, /buzon).
ALTER TABLE a_quien_acudir ALTER COLUMN sector_id DROP NOT NULL;
ALTER TABLE a_quien_acudir ADD COLUMN area_propia BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE a_quien_acudir ADD COLUMN destino VARCHAR(120);
ALTER TABLE a_quien_acudir ADD COLUMN enlace VARCHAR(200);
