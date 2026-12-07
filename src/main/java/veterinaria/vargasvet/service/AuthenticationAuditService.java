package veterinaria.vargasvet.service;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import veterinaria.vargasvet.domain.entity.AuditLog;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.repository.AuditLogRepository;
import veterinaria.vargasvet.security.AccountLockoutService;
import veterinaria.vargasvet.security.ClientIpResolver;
import veterinaria.vargasvet.security.SecurityTokenUtils;
import veterinaria.vargasvet.util.AppClock;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auditoria de eventos de autenticacion que deben persistir incluso cuando la
 * operacion principal termina con credenciales invalidas y hace rollback.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthenticationAuditService {

    public static final String ACCION_LOGIN_FALLIDO = "LOGIN_FALLIDO";
    public static final String ACCION_CUENTA_BLOQUEADA = "ALERTA_CUENTA_BLOQUEADA";
    public static final String ACCION_INTENTOS_DESDE_UNA_IP = "ALERTA_INTENTOS_DESDE_UNA_IP";
    private static final Pattern REFERENCIA = Pattern.compile("referencia ([0-9a-f]{12})");
    private static final int MAXIMO_DE_DETALLES_A_REVISAR = 500;

    private final AuditLogRepository auditLogRepository;
    private final AuditRealtimePublisher auditRealtimePublisher;
    private final ObjectProvider<HttpServletRequest> requestProvider;
    private final ClientIpResolver clientIpResolver;
    private final AccountLockoutService accountLockoutService;
    private final PlatformTransactionManager transactionManager;
    private final NotificadorAccesoAnomalo notificadorAccesoAnomalo;

    @Value("${app.access-alert.accounts-per-ip:5}")
    private int cuentasPorIp = 5;

    @Value("${app.access-alert.window-minutes:15}")
    private int ventanaMinutos = 15;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordLoginFailure(Usuario knownUser, String attemptedIdentifier, String reason) {
        String subjectHash = SecurityTokenUtils.hash(normalize(attemptedIdentifier)).substring(0, 12);
        save(knownUser, "LOGIN_FALLIDO",
                "Intento de inicio de sesión rechazado (" + reason + ", referencia " + subjectHash + ").");
    }

    /**
     * Registra una contraseña incorrecta y actualiza el bloqueo de la credencial
     * concreta. La clave de bloqueo ya incluye empresa/plataforma; el identificador
     * separado se utiliza solo para generar la referencia anónima de auditoría.
     */
    public void recordInvalidCredentials(Usuario knownUser, String attemptedIdentifier, String lockoutKey) {
        String subjectHash = SecurityTokenUtils.hash(normalize(attemptedIdentifier)).substring(0, 12);
        TransactionTemplate nuevaTransaccion = new TransactionTemplate(transactionManager);
        nuevaTransaccion.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        nuevaTransaccion.executeWithoutResult(status -> save(knownUser, "LOGIN_FALLIDO",
                "Intento de inicio de sesión rechazado (credenciales inválidas, referencia "
                        + subjectHash + ")."));
        boolean cuentaBloqueada = accountLockoutService.registerFailedAttempt(lockoutKey);
        vigilarAcceso(knownUser, subjectHash, cuentaBloqueada);
    }

    private void vigilarAcceso(Usuario usuario, String referencia, boolean cuentaBloqueada) {
        try {
            if (cuentaBloqueada && usuario != null) {
                alertarCuentaBloqueada(usuario, referencia);
            }
            alertarIntentosDesdeUnaIp(usuario);
        } catch (RuntimeException ex) {
            log.warn("No se pudo evaluar la actividad de acceso anómala: {}", ex.getClass().getSimpleName());
        }
    }

    private void alertarCuentaBloqueada(Usuario usuario, String referencia) {
        String detalle = "La cuenta se bloqueó por " + accountLockoutService.maxFailedAttempts()
                + " intentos fallidos en menos de " + accountLockoutService.observationMinutes()
                + " minutos. El bloqueo dura " + accountLockoutService.lockoutMinutes() + " minutos.";
        registrarAlerta(usuario, ACCION_CUENTA_BLOQUEADA, detalle + " (referencia " + referencia + ")");
        notificadorAccesoAnomalo.avisarAlAdministradorDeLaPlataforma(usuario, "cuenta bloqueada por intentos fallidos", detalle);
    }

    private void alertarIntentosDesdeUnaIp(Usuario usuario) {
        String ip = clientIpResolver.resolve(requestProvider.getIfAvailable());
        if (ip == null || ip.isBlank()) {
            return;
        }
        LocalDateTime desde = AppClock.now().minusMinutes(ventanaMinutos);
        if (auditLogRepository.existsByActionAndIpAddressAndTimestampGreaterThanEqual(
                ACCION_INTENTOS_DESDE_UNA_IP, ip, desde)) {
            return;
        }
        List<String> detalles = auditLogRepository.detallesDeUnaIpDesde(
                ACCION_LOGIN_FALLIDO, ip, desde, PageRequest.of(0, MAXIMO_DE_DETALLES_A_REVISAR));
        Set<String> cuentas = new HashSet<>();
        for (String detalle : detalles) {
            Matcher coincidencia = detalle == null ? null : REFERENCIA.matcher(detalle);
            if (coincidencia != null && coincidencia.find()) {
                cuentas.add(coincidencia.group(1));
            }
        }
        if (cuentas.size() < cuentasPorIp) {
            return;
        }
        String detalle = "Desde una misma dirección se rechazaron intentos de acceso a " + cuentas.size()
                + " cuentas distintas en " + ventanaMinutos + " minutos (umbral " + cuentasPorIp + ").";
        registrarAlerta(usuario, ACCION_INTENTOS_DESDE_UNA_IP, detalle);
        notificadorAccesoAnomalo.avisarAlAdministradorDeLaPlataforma(usuario, "intentos de acceso a varias cuentas", detalle);
    }

    private void registrarAlerta(Usuario usuario, String accion, String detalle) {
        TransactionTemplate nuevaTransaccion = new TransactionTemplate(transactionManager);
        nuevaTransaccion.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        nuevaTransaccion.executeWithoutResult(status -> save(usuario, accion, detalle));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Usuario usuario, String action, String details) {
        save(usuario, action, details);
    }

    private void save(Usuario usuario, String action, String details) {
        HttpServletRequest request = requestProvider.getIfAvailable();
        AuditLog saved = auditLogRepository.save(AuditLog.builder()
                .timestamp(AppClock.now())
                .userId(usuario != null ? usuario.getId() : null)
                .userRole(null)
                .companyId(usuario != null && usuario.getCompany() != null ? usuario.getCompany().getId() : null)
                .companyName(usuario != null && usuario.getCompany() != null ? usuario.getCompany().getName() : null)
                .action(action)
                .module("Seguridad")
                .details(details)
                .ipAddress(clientIpResolver.resolve(request))
                .dispositivo(request == null ? null : veterinaria.vargasvet.util.DispositivoInfo.describir(request.getHeader("User-Agent")))
                .correlationId(MDC.get("correlationId"))
                .outcome(action != null && action.contains("FALLIDO") ? "FAILED" : "SUCCESS")
                .build());
        auditRealtimePublisher.publishAfterCommit(saved);
    }

    private String normalize(String value) {
        return value == null ? "unknown" : value.trim().toLowerCase(Locale.ROOT);
    }
}
