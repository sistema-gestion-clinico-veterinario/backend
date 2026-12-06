UPDATE historia_clinica hc
SET activa = m.activo
FROM mascota m
WHERE hc.mascota_id = m.id
  AND hc.activa IS DISTINCT FROM m.activo;
