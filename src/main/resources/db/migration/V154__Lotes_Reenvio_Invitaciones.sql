CREATE TABLE IF NOT EXISTS reenvio_invitaciones_lote (
    id BIGSERIAL PRIMARY KEY,
    company_id INTEGER NOT NULL REFERENCES company(id),
    solicitado_por_id INTEGER,
    estado VARCHAR(20) NOT NULL,
    total INTEGER NOT NULL,
    procesadas INTEGER NOT NULL DEFAULT 0,
    enviadas INTEGER NOT NULL DEFAULT 0,
    omitidas INTEGER NOT NULL DEFAULT 0,
    fallidas INTEGER NOT NULL DEFAULT 0,
    resultados TEXT,
    creado_at TIMESTAMP NOT NULL,
    actualizado_at TIMESTAMP NOT NULL,
    terminado_at TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_reenvio_invitaciones_lote_empresa ON reenvio_invitaciones_lote (company_id, estado);
