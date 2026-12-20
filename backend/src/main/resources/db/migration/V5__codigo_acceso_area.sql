-- Código de acceso para ver, en solo lectura, las tareas y el avance de un área ajena (modo demo).
-- Solo el hash BCrypt, nunca el código. Nullable: un área sin hash no se puede desbloquear. Ninguna migración lo
-- completa: lo hace el DataSeeder (solo con app.seed=true) desde app.demo.codigo-acceso-area.
ALTER TABLE sectores ADD COLUMN codigo_acceso_hash VARCHAR(100);
