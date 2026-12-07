ALTER TABLE audit_logs ADD COLUMN IF NOT EXISTS user_id INTEGER;
ALTER TABLE system_logs ADD COLUMN IF NOT EXISTS user_id INTEGER;

CREATE INDEX IF NOT EXISTS idx_audit_logs_user_id
    ON audit_logs (user_id, timestamp);

COMMENT ON COLUMN audit_logs.user_id IS
    'Identificador interno de la persona que realizó la acción. Reemplaza al correo, que ya no se guarda en la auditoría.';

DO $$
DECLARE
    vinculados bigint := 0;
    sin_vincular bigint := 0;
    con_correo_en_texto bigint := 0;
    tecnicos_vinculados bigint := 0;
    tecnicos_sin_vincular bigint := 0;
    filas bigint;
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema()
                 AND table_name = 'audit_logs' AND column_name = 'user_email') THEN
        WITH pares AS (
            SELECT DISTINCT LOWER(user_email) AS correo, company_id
            FROM audit_logs
            WHERE user_id IS NULL AND user_email IS NOT NULL
        ),
        por_empresa AS (
            SELECT p.correo, p.company_id, MIN(u.id) AS usuario_id, COUNT(u.id) AS coincidencias
            FROM pares p
            JOIN usuario u ON LOWER(u.email) = p.correo AND u.company_id IS NOT DISTINCT FROM p.company_id
            GROUP BY p.correo, p.company_id
        )
        UPDATE audit_logs a
        SET user_id = pe.usuario_id
        FROM por_empresa pe
        WHERE a.user_id IS NULL
          AND a.user_email IS NOT NULL
          AND pe.coincidencias = 1
          AND LOWER(a.user_email) = pe.correo
          AND a.company_id IS NOT DISTINCT FROM pe.company_id;
        GET DIAGNOSTICS filas = ROW_COUNT;
        vinculados := filas;

        WITH unicos AS (
            SELECT LOWER(email) AS correo, MIN(id) AS usuario_id
            FROM usuario
            GROUP BY LOWER(email)
            HAVING COUNT(*) = 1
        )
        UPDATE audit_logs a
        SET user_id = un.usuario_id
        FROM unicos un
        WHERE a.user_id IS NULL
          AND a.user_email IS NOT NULL
          AND LOWER(a.user_email) = un.correo;
        GET DIAGNOSTICS filas = ROW_COUNT;
        vinculados := vinculados + filas;

        SELECT COUNT(*) INTO sin_vincular
        FROM audit_logs
        WHERE user_id IS NULL AND user_email IS NOT NULL;

        UPDATE audit_logs
        SET user_email = NULL
        WHERE user_email IS NOT NULL;
    END IF;

    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema()
                 AND table_name = 'system_logs' AND column_name = 'user_email') THEN
        PERFORM set_config('softvet.log_maintenance', 'on', true);
        WITH unicos AS (
            SELECT LOWER(email) AS correo, MIN(id) AS usuario_id
            FROM usuario
            GROUP BY LOWER(email)
            HAVING COUNT(*) = 1
        )
        UPDATE system_logs s
        SET user_id = un.usuario_id
        FROM unicos un
        WHERE s.user_id IS NULL
          AND s.user_email IS NOT NULL
          AND LOWER(s.user_email) = un.correo;
        GET DIAGNOSTICS filas = ROW_COUNT;
        tecnicos_vinculados := filas;

        SELECT COUNT(*) INTO tecnicos_sin_vincular
        FROM system_logs
        WHERE user_id IS NULL AND user_email IS NOT NULL;

        UPDATE system_logs
        SET user_email = NULL
        WHERE user_email IS NOT NULL;
        PERFORM set_config('softvet.log_maintenance', 'off', true);
    END IF;

    UPDATE audit_logs
    SET details = regexp_replace(details,
            '[A-Za-z0-9._%+-]+@(?!anonimizado\.invalid)[A-Za-z0-9.-]+\.[A-Za-z]{2,}', '[correo]', 'g'),
        previous_value = regexp_replace(previous_value,
            '[A-Za-z0-9._%+-]+@(?!anonimizado\.invalid)[A-Za-z0-9.-]+\.[A-Za-z]{2,}', '[correo]', 'g'),
        new_value = regexp_replace(new_value,
            '[A-Za-z0-9._%+-]+@(?!anonimizado\.invalid)[A-Za-z0-9.-]+\.[A-Za-z]{2,}', '[correo]', 'g')
    WHERE details ~ '@(?!anonimizado\.invalid)[A-Za-z0-9.-]+\.[A-Za-z]{2,}'
       OR previous_value ~ '@(?!anonimizado\.invalid)[A-Za-z0-9.-]+\.[A-Za-z]{2,}'
       OR new_value ~ '@(?!anonimizado\.invalid)[A-Za-z0-9.-]+\.[A-Za-z]{2,}';
    GET DIAGNOSTICS con_correo_en_texto = ROW_COUNT;

    IF vinculados + sin_vincular + con_correo_en_texto + tecnicos_vinculados + tecnicos_sin_vincular > 0 THEN
        INSERT INTO audit_logs (timestamp, action, module, details, outcome)
        VALUES ((now() AT TIME ZONE 'America/Lima'), 'SEUDONIMIZAR_AUDITORIA', 'Seguridad',
                'Se reemplazó el correo de los registros de auditoría por el identificador interno de la persona: '
                || vinculados || ' registros vinculados a su identificador, ' || sin_vincular
                || ' sin persona identificable (correo retirado) y ' || con_correo_en_texto
                || ' con correos retirados del texto descriptivo. En el registro técnico de solicitudes: '
                || tecnicos_vinculados || ' vinculados y ' || tecnicos_sin_vincular || ' sin persona identificable.',
                'SUCCESS');
    END IF;
END
$$;
