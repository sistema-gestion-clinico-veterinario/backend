CREATE TABLE IF NOT EXISTS alertas_descarga_masiva (
    id BIGSERIAL PRIMARY KEY,
    company_id INTEGER NOT NULL REFERENCES company(id),
    user_id INTEGER NOT NULL,
    descargas INTEGER NOT NULL,
    umbral INTEGER NOT NULL,
    ventana_minutos INTEGER NOT NULL,
    detectada_at TIMESTAMP NOT NULL,
    actualizada_at TIMESTAMP NOT NULL,
    revisada_at TIMESTAMP,
    revisada_por_id INTEGER
);

CREATE INDEX IF NOT EXISTS idx_alertas_descarga_empresa ON alertas_descarga_masiva (company_id, detectada_at DESC);
CREATE INDEX IF NOT EXISTS idx_alertas_descarga_usuario ON alertas_descarga_masiva (user_id, detectada_at DESC);
