CREATE TABLE IF NOT EXISTS caja_cajero (
    id           BIGSERIAL PRIMARY KEY,
    caja_id      BIGINT       NOT NULL REFERENCES caja (id) ON DELETE CASCADE,
    usuario_id   INTEGER      NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
    company_id   INTEGER      NOT NULL,
    asignado_at  TIMESTAMP    NOT NULL,
    asignado_por VARCHAR(150),
    CONSTRAINT uq_caja_cajero UNIQUE (caja_id, usuario_id)
);

CREATE INDEX IF NOT EXISTS idx_caja_cajero_usuario ON caja_cajero (usuario_id, company_id);
