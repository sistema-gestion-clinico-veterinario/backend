package veterinaria.vargasvet.security;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AccountLockoutService {

    private final JdbcTemplate jdbcTemplate;

    @Value("${app.account-lockout.max-failed-attempts:5}")
    private int maxFailedAttempts = 5;

    @Value("${app.account-lockout.lockout-minutes:30}")
    private int lockoutMinutes = 30;

    @Value("${app.account-lockout.observation-minutes:15}")
    private int observationMinutes = 15;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void assertNotLocked(String identifier) {
        String key = accountKey(identifier);
        // Un bloqueo vencido inicia un ciclo limpio. Mantener el contador anterior
        // haría que un único error posterior volviera a bloquear inmediatamente.
        jdbcTemplate.update(
                "DELETE FROM account_lockouts WHERE account_key = ? "
                        + "AND locked_until IS NOT NULL AND locked_until <= CURRENT_TIMESTAMP",
                key);
        Timestamp lockedUntil = jdbcTemplate.query(
                "SELECT locked_until FROM account_lockouts WHERE account_key = ?",
                rs -> rs.next() ? rs.getTimestamp("locked_until") : null,
                key);
        if (lockedUntil != null && lockedUntil.toInstant().isAfter(Instant.now())) {
            throw new BadCredentialsException("Credenciales inválidas");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean registerFailedAttempt(String identifier) {
        String key = accountKey(identifier);
        Instant now = Instant.now();
        Instant observationStartedAt = now.minus(Duration.ofMinutes(observationMinutes));

        Integer attempts = jdbcTemplate.queryForObject("""
                INSERT INTO account_lockouts (account_key, failed_attempts, locked_until, updated_at)
                VALUES (?, 1, NULL, ?)
                ON CONFLICT (account_key) DO UPDATE SET
                    failed_attempts = CASE
                        WHEN account_lockouts.updated_at < ? THEN 1
                        ELSE account_lockouts.failed_attempts + 1
                    END,
                    locked_until = CASE
                        WHEN account_lockouts.updated_at < ? THEN NULL
                        ELSE account_lockouts.locked_until
                    END,
                    updated_at = EXCLUDED.updated_at
                RETURNING failed_attempts
                """, Integer.class, key, Timestamp.from(now), Timestamp.from(observationStartedAt),
                Timestamp.from(observationStartedAt));

        if (attempts != null && attempts >= maxFailedAttempts) {
            jdbcTemplate.update(
                    "UPDATE account_lockouts SET locked_until = ? WHERE account_key = ?",
                    Timestamp.from(now.plus(Duration.ofMinutes(lockoutMinutes))), key);
        }
        return attempts != null && attempts == maxFailedAttempts;
    }

    public int maxFailedAttempts() {
        return maxFailedAttempts;
    }

    public int lockoutMinutes() {
        return lockoutMinutes;
    }

    public int observationMinutes() {
        return observationMinutes;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registerSuccessfulLogin(String identifier) {
        jdbcTemplate.update("DELETE FROM account_lockouts WHERE account_key = ?", accountKey(identifier));
    }

    /** Para cuando la persona recupera el acceso por otra vía (restablecer contraseña con token):
     * evita que siga bloqueada tras haber demostrado que controla su correo. Se ejecuta en la
     * transacción del llamador y ignora identificadores vacíos para no tocar el contador "unknown". */
    public void clearLockout(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return;
        }
        jdbcTemplate.update("DELETE FROM account_lockouts WHERE account_key = ?", accountKey(identifier));
    }

    @Scheduled(cron = "${app.account-lockout.cleanup-cron:0 27 * * * *}")
    public void deleteStaleCounters() {
        jdbcTemplate.update(
                "DELETE FROM account_lockouts WHERE (locked_until IS NULL OR locked_until < CURRENT_TIMESTAMP) "
                        + "AND updated_at < CURRENT_TIMESTAMP - INTERVAL '7 days'");
    }

    private String accountKey(String identifier) {
        String safe = identifier == null || identifier.isBlank()
                ? "unknown"
                : identifier.trim().toLowerCase(Locale.ROOT);
        return SecurityTokenUtils.hash("account-lockout:" + safe);
    }
}
