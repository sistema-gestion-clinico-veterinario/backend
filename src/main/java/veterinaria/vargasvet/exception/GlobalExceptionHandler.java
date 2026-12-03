package veterinaria.vargasvet.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import veterinaria.vargasvet.security.IndisponibilidadDeBaseDeDatos;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import veterinaria.vargasvet.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(SessionInactivityException.class)
    public ResponseEntity<java.util.Map<String, Object>> handleSessionInactivity(SessionInactivityException ex) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("success", false);
        body.put("message", ex.getMessage());
        body.put("data", null);
        body.put("code", SessionInactivityException.CODE);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiResponse<Void>> handleBadCredentials(BadCredentialsException ex,
                                                                  HttpServletRequest request) {
        // Mismo motivo que handleDisabled: solo en login hay que ocultar el porqué (evita
        // enumerar cuentas). Fuera de login (refresh, cambio de correo, etc.) ya hay una
        // sesión existente - no hay riesgo de adivinar credenciales, así que se muestra el
        // motivo real en vez de un genérico que hoy obliga a adivinar por qué falló.
        String message = isLoginEndpoint(request)
                ? "Credenciales inválidas"
                : ex.getMessage();
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiResponse<>(false, message, null));
    }

    @ExceptionHandler(DisabledException.class)
    public ResponseEntity<ApiResponse<Void>> handleDisabled(DisabledException ex,
                                                            HttpServletRequest request) {
        // En login, un desconocido no debe distinguir "cuenta inactiva" de "credenciales
        // incorrectas" (evita enumerar cuentas). Fuera de login (ej. /auth/refresh, que se
        // dispara solo mientras la sesion ya estaba abierta) ese riesgo no aplica - ahí sí
        // se muestra el motivo real que ya trae la excepcion, en vez de un genérico que
        // obliga al usuario a adivinar por qué se quedó fuera.
        String message = isLoginEndpoint(request)
                ? "Credenciales inválidas"
                : ex.getMessage();
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiResponse<>(false, message, null));
    }

    /** /auth/login y /auth/admin-login comparten el mismo mensaje generico de
     * credenciales invalidas (por seguridad, no revelan detalle del motivo). */
    private boolean isLoginEndpoint(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri.endsWith("/auth/login") || uri.endsWith("/auth/admin-login")
                || uri.endsWith("/auth/google/exchange");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiResponse<>(false, ex.getMessage(), null));
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleRateLimitExceeded(RateLimitExceededException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()))
                .body(new ApiResponse<>(false, ex.getMessage(), null));
    }

    @ExceptionHandler(AutorizacionIaRequeridaException.class)
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> handleAutorizacionIa(AutorizacionIaRequeridaException ex) {
        java.util.Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("code", "IA_SIN_AUTORIZACION");
        data.put("apoderadoId", ex.getApoderadoId());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ApiResponse<>(false, ex.getMessage(), data));
    }

    @ExceptionHandler(AccountClosedException.class)
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> handleAccountClosed(AccountClosedException ex) {
        java.util.Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("code", "CUENTA_CERRADA");
        data.put("reactivableHasta", ex.getReactivableHasta() == null ? null : ex.getReactivableHasta().toString());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiResponse<>(false, ex.getMessage(), data));
    }

    @ExceptionHandler(CodeResendTooSoonException.class)
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> handleCodeResendTooSoon(CodeResendTooSoonException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()))
                .body(new ApiResponse<>(false, ex.getMessage(),
                        java.util.Map.of("retryAfterSeconds", ex.getRetryAfterSeconds())));
    }

    @ExceptionHandler(ClienteInactivoException.class)
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> handleClienteInactivo(ClienteInactivoException ex) {
        java.util.Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("code", "CLIENTE_INACTIVO");
        data.put("apoderadoId", ex.getApoderadoId());
        data.put("tipoInactividad", ex.getTipoInactividad().name());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiResponse<>(false, ex.getMessage(), data));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgumentException(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiResponse<>(false, ex.getMessage(), null));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalStateException(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ApiResponse<>(false, ex.getMessage(), null));
    }

    @ExceptionHandler(MailDeliveryException.class)
    public ResponseEntity<ApiResponse<Void>> handleMailDelivery(MailDeliveryException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ApiResponse<>(false, ex.getMessage(), null));
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleResourceNotFoundException(ResourceNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiResponse<>(false, ex.getMessage(), null));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleOptimisticLocking(ObjectOptimisticLockingFailureException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiResponse<>(false, "La consulta cambió mientras editabas. Tus datos continúan en pantalla; no recargues la página y vuelve a intentar.", null));
    }

    @ExceptionHandler(StalePermissionConfigurationException.class)
    public ResponseEntity<ApiResponse<Void>> handleStalePermissionConfiguration(
            StalePermissionConfigurationException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiResponse<>(false, ex.getMessage(), null));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String mensaje = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getDefaultMessage())
                .findFirst()
                .orElse("Error de validación");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiResponse<>(false, mensaje, null));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        String mensaje = ex.getConstraintViolations().stream()
                .map(violacion -> violacion.getMessage())
                .findFirst()
                .orElse("Error de validación");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiResponse<>(false, mensaje, null));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleBodyNotReadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiResponse<>(false, "El cuerpo de la solicitud no tiene el formato esperado", null));
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMultipart(MultipartException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiResponse<>(false, "La solicitud debe incluir el archivo en formato multipart", null));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiResponse<>(false, "El valor del parámetro '" + ex.getName() + "' no es válido", null));
    }

    @ExceptionHandler(AsyncRequestTimeoutException.class)
    public ResponseEntity<Void> handleAsyncRequestTimeout(AsyncRequestTimeoutException ex) {
        // No se escribe ApiResponse aquí: una petición de IA puede tener ya fijado
        // text/event-stream y un cuerpo JSON provocaría HttpMessageNotWritableException.
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ApiResponse<Void>> handleRuntimeException(RuntimeException ex,
                                                                    HttpServletRequest request) {
        if (IndisponibilidadDeBaseDeDatos.es(ex)) {
            log.warn("Base de datos no disponible procesando {} {}: {}", request.getMethod(), request.getRequestURI(),
                    ex.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .header("Retry-After", String.valueOf(IndisponibilidadDeBaseDeDatos.REINTENTAR_EN_SEGUNDOS))
                    .body(new ApiResponse<>(false, IndisponibilidadDeBaseDeDatos.MENSAJE, null));
        }
        log.error("Error no controlado procesando {} {}", request.getMethod(), request.getRequestURI(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiResponse<>(false,
                        "Ocurrió un error interno. Si el problema continúa, contacte a soporte.", null));
    }
}
