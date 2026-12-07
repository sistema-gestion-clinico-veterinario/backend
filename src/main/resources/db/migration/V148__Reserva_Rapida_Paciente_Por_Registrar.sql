ALTER TABLE apoderado ADD COLUMN IF NOT EXISTS datos_pendientes BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE mascota ADD COLUMN IF NOT EXISTS datos_pendientes BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE citas ADD COLUMN IF NOT EXISTS reserva_nombre_mascota VARCHAR(80);
ALTER TABLE citas ADD COLUMN IF NOT EXISTS reserva_nombre_contacto VARCHAR(120);
ALTER TABLE citas ADD COLUMN IF NOT EXISTS reserva_telefono VARCHAR(20);

CREATE UNIQUE INDEX IF NOT EXISTS uq_apoderado_por_registrar_empresa
    ON apoderado (company_id) WHERE datos_pendientes;
