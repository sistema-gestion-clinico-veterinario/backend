CREATE TABLE IF NOT EXISTS reporte_diagnostico_ia (
    id BIGSERIAL PRIMARY KEY,
    mascota_id BIGINT NOT NULL REFERENCES mascota(id),
    company_id INTEGER NOT NULL REFERENCES company(id),
    creado_por_usuario_id INTEGER NOT NULL REFERENCES usuario(id),
    creado_por_nombre VARCHAR(200) NOT NULL,
    creado_por_email VARCHAR(255) NOT NULL,
    rol VARCHAR(80) NOT NULL,
    escenario VARCHAR(80),
    contenido_json TEXT NOT NULL,
    creado_en TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_reporte_ia_mascota_fecha
    ON reporte_diagnostico_ia(company_id, mascota_id, creado_en DESC);
