-- Columna aditiva: marca cuándo se finalizó explícitamente la sesión.
-- NULL = activa o expirada por TTL; NOT NULL = cerrada por el usuario.
ALTER TABLE navegaciones
    ADD COLUMN finalizada_en TIMESTAMPTZ;
