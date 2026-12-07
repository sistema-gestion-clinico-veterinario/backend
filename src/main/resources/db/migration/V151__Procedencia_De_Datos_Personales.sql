CREATE TABLE IF NOT EXISTS procedencia_dato_personal (
    id BIGSERIAL PRIMARY KEY,
    company_id INTEGER NOT NULL REFERENCES company(id),
    titular_usuario_id INTEGER NOT NULL,
    actor_usuario_id INTEGER,
    evento VARCHAR(20) NOT NULL,
    fuente VARCHAR(30) NOT NULL,
    finalidad VARCHAR(40) NOT NULL,
    datos VARCHAR(400) NOT NULL,
    constancia_aviso_id BIGINT,
    registrado_en TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_procedencia_titular ON procedencia_dato_personal (company_id, titular_usuario_id, registrado_en DESC);
CREATE INDEX IF NOT EXISTS idx_procedencia_actor ON procedencia_dato_personal (actor_usuario_id, registrado_en DESC);
