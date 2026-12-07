ALTER TABLE movimiento_caja ADD COLUMN IF NOT EXISTS purchase_id BIGINT;

CREATE INDEX IF NOT EXISTS idx_movimiento_caja_purchase
    ON movimiento_caja (purchase_id)
    WHERE purchase_id IS NOT NULL;
