CREATE TABLE IF NOT EXISTS segundo_factor_plataforma (
    usuario_id INTEGER PRIMARY KEY REFERENCES usuario(id) ON DELETE CASCADE,
    secreto_cifrado TEXT NOT NULL,
    activo BOOLEAN NOT NULL DEFAULT FALSE,
    ultimo_paso BIGINT NOT NULL DEFAULT 0,
    creado_at TIMESTAMP NOT NULL,
    activado_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS codigo_recuperacion_plataforma (
    id BIGSERIAL PRIMARY KEY,
    usuario_id INTEGER NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
    codigo_hash VARCHAR(64) NOT NULL,
    creado_at TIMESTAMP NOT NULL,
    usado_at TIMESTAMP,
    CONSTRAINT uq_codigo_recuperacion_plataforma UNIQUE (usuario_id, codigo_hash)
);

CREATE TABLE IF NOT EXISTS enlace_segundo_factor (
    token_hash VARCHAR(64) PRIMARY KEY,
    usuario_id INTEGER NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
    expira_at TIMESTAMP NOT NULL,
    usado_at TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_enlace_segundo_factor_usuario ON enlace_segundo_factor (usuario_id);
CREATE INDEX IF NOT EXISTS idx_enlace_segundo_factor_expira ON enlace_segundo_factor (expira_at);

COMMENT ON TABLE segundo_factor_plataforma IS
    'Segundo factor (TOTP) de las cuentas de plataforma. Sin fila o con activo = FALSE la cuenta no puede iniciar sesion.';
COMMENT ON COLUMN segundo_factor_plataforma.secreto_cifrado IS
    'Secreto TOTP cifrado con AES-256-GCM; la clave vive en el entorno de la aplicacion, nunca en la base de datos.';
COMMENT ON COLUMN segundo_factor_plataforma.ultimo_paso IS
    'Ultimo intervalo de 30 s aceptado: un mismo codigo no se acepta dos veces, ni entre instancias.';
COMMENT ON COLUMN codigo_recuperacion_plataforma.codigo_hash IS
    'HMAC-SHA-256 del codigo con la clave de la aplicacion; el codigo en claro solo se muestra una vez.';
COMMENT ON TABLE enlace_segundo_factor IS
    'Enlace de un solo uso enviado al correo para activar el segundo factor; solo se guarda su SHA-256.';
