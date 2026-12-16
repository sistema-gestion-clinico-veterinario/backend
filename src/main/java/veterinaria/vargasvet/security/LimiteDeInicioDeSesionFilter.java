package veterinaria.vargasvet.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

@Component
public class LimiteDeInicioDeSesionFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(LimiteDeInicioDeSesionFilter.class);

    private static final Set<String> RUTAS_POST = Set.of(
            "/auth/login",
            "/auth/admin-login",
            "/auth/admin-login/segundo-factor/iniciar",
            "/auth/admin-login/segundo-factor/confirmar",
            "/auth/google/reactivate");

    private static final Set<String> RUTAS_GET = Set.of("/auth/google/callback");

    private final LimitadorDeInicioDeSesion limitador;

    public LimiteDeInicioDeSesionFilter(
            @Value("${spring.datasource.hikari.maximum-pool-size:10}") int tamanoDelPool,
            @Value("${app.login.max-concurrent:0}") int configurado,
            @Value("${app.login.queue-timeout-ms:15000}") long esperaMaximaMs) {
        this.limitador = new LimitadorDeInicioDeSesion(tamanoDelPool, configurado, esperaMaximaMs);
        log.info("Inicios de sesión simultáneos permitidos por instancia: {} (pool de {} conexiones)",
                limitador.maximoSimultaneos(), tamanoDelPool);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!aplica(request)) {
            chain.doFilter(request, response);
            return;
        }
        boolean adquirido;
        try {
            adquirido = limitador.adquirir();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            adquirido = false;
        }
        if (!adquirido) {
            log.warn("Inicio de sesión rechazado por saturación: {} en curso, límite {}",
                    limitador.enCurso(), limitador.maximoSimultaneos());
            responderSaturado(response);
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            limitador.liberar();
        }
    }

    boolean aplica(HttpServletRequest request) {
        String ruta = request.getRequestURI();
        if (ruta == null) {
            return false;
        }
        Set<String> rutas = "POST".equalsIgnoreCase(request.getMethod()) ? RUTAS_POST
                : "GET".equalsIgnoreCase(request.getMethod()) ? RUTAS_GET : Set.of();
        return rutas.stream().anyMatch(ruta::endsWith);
    }

    private void responderSaturado(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json");
        response.setHeader("Retry-After", "5");
        response.getWriter().write(
                "{\"success\":false,\"message\":\"Estamos atendiendo muchos inicios de sesión. Intenta de nuevo en unos segundos.\",\"data\":null}");
    }
}
