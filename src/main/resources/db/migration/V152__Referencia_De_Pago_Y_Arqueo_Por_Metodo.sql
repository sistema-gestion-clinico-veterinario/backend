ALTER TABLE purchases
    ADD COLUMN IF NOT EXISTS referencia_operacion VARCHAR(30),
    ADD COLUMN IF NOT EXISTS ultimos_digitos VARCHAR(4);

ALTER TABLE movimiento_caja
    ADD COLUMN IF NOT EXISTS referencia_operacion VARCHAR(30),
    ADD COLUMN IF NOT EXISTS ultimos_digitos VARCHAR(4);

ALTER TABLE sesion_caja
    ADD COLUMN IF NOT EXISTS yape_declarado NUMERIC(12, 2),
    ADD COLUMN IF NOT EXISTS plin_declarado NUMERIC(12, 2),
    ADD COLUMN IF NOT EXISTS tarjeta_declarado NUMERIC(12, 2);
