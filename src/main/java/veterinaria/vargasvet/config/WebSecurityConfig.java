package veterinaria.vargasvet.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import veterinaria.vargasvet.security.JWTFilter;
import veterinaria.vargasvet.security.SessionCookies;
import veterinaria.vargasvet.security.JwtAuthenticationEntryPoint;
import veterinaria.vargasvet.security.CookieSecurityFilter;
import veterinaria.vargasvet.security.BackupReportTokenFilter;
import veterinaria.vargasvet.security.RequestTraceFilter;
import veterinaria.vargasvet.security.RateLimitFilter;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Configuration
@RequiredArgsConstructor
@EnableWebSecurity
@EnableMethodSecurity
public class WebSecurityConfig {

    private final JWTFilter jwtFilter;
    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    private final veterinaria.vargasvet.security.RateLimitFilter rateLimitFilter;
    private final CookieSecurityFilter cookieSecurityFilter;
    private final BackupReportTokenFilter backupReportTokenFilter;
    private final RequestTraceFilter requestTraceFilter;

    @Value("${cors.allowed-origins:https://systemvetfrontend.vercel.app,http://localhost:4200}")
    private String allowedOriginsRaw;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {

        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(csrf -> csrf.disable())

                .authorizeHttpRequests(auth -> auth

                        // Permitir preflight CORS
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                        // Endpoints públicos
                        .requestMatchers(
                                "/auth/login",
                                "/auth/admin-login",
                                "/auth/account/reactivate",
                                "/auth/google/intent",
                                "/auth/google/start",
                                "/auth/google/callback",
                                "/auth/google/exchange",
                                "/auth/google/reactivate",
                                "/auth/refresh",
                                "/auth/logout",
                                "/auth/resend-verification",
                                "/auth/resend-verification-by-token",
                                "/auth/forgot-password",
                                "/auth/reset-password",
                                "/auth/email-change/confirm-current",
                                "/auth/email-change/cancel",
                                "/auth/email-change/confirm-new",
                                "/auth/validate-reset-token",
                                "/legal/current",
                                "/health",
                                "/internal/backups/events",
                                "/setup/**",
                                "/auth/setup-account",
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/ws/**",
                                "/actuator/health",
                                "/actuator/health/liveness",
                                "/actuator/health/readiness",
                                "/error"
                        ).permitAll()

                        .requestMatchers(HttpMethod.GET, "/media/**").permitAll()

                        // Marca de empresa por slug: se consulta ANTES de iniciar sesion
                        // (pinta el login), nunca expone datos sensibles - ver PublicCompanyController.
                        .requestMatchers(HttpMethod.GET, "/company/branding/**").permitAll()

                        // Buscador de clinica para el login sin slug - mismo motivo que branding.
                        .requestMatchers(HttpMethod.GET, "/company/search").permitAll()

                        .requestMatchers(HttpMethod.GET, "/public/privacidad/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/public/legal/**").permitAll()

                        .requestMatchers("/actuator/**").denyAll()

                        // Todo lo demás requiere auth
                        .anyRequest().authenticated()
                )

                .exceptionHandling(e -> e
                        .authenticationEntryPoint(jwtAuthenticationEntryPoint)
                )

                .sessionManagement(s -> s
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .headers(headers -> headers
                        .frameOptions(frame -> frame.deny())
                        .contentTypeOptions(contentType -> {})
                        .referrerPolicy(referrer -> referrer.policy(
                                org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .permissionsPolicyHeader(policy -> policy.policy("camera=(), microphone=(), geolocation=()"))
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .preload(true)
                                .maxAgeInSeconds(31536000))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; "
                                        + "frame-ancestors 'none'; "
                                        + "object-src 'none'; "
                                        + "base-uri 'self'; "
                                        + "form-action 'self'"))
                );

        // Registrar primero JWT contra un filtro estándar con orden conocido.
        // Los filtros personalizados pueden referenciarlo después sin depender
        // del orden en que Spring descubra sus beans.
        http.addFilterBefore(
                jwtFilter,
                UsernamePasswordAuthenticationFilter.class
        );

        // Validar el origen de las cookies antes de procesar la autenticación.
        http.addFilterBefore(cookieSecurityFilter, JWTFilter.class);

        // Autenticar primero el canal máquina-a-máquina de GitHub Actions. Se registra después del filtro
        // de cookies porque Spring solo conoce el orden de un filtro personalizado una vez añadido.
        http.addFilterBefore(backupReportTokenFilter, CookieSecurityFilter.class);

        // Correlacionar después de JWT permite asociar empresa y usuario autenticado.
        http.addFilterAfter(
                requestTraceFilter,
                JWTFilter.class
        );

        // Rate limit queda dentro de la traza para registrar también sus rechazos.
        http.addFilterAfter(rateLimitFilter, RequestTraceFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {

        CorsConfiguration config = new CorsConfiguration();

        List<String> origins = Arrays.stream(allowedOriginsRaw.split(","))
                .map(String::trim)
                .map(o -> o.endsWith("/") ? o.substring(0, o.length() - 1) : o)
                .filter(o -> !o.isBlank())
                .collect(Collectors.toList());
        if (origins.isEmpty() || origins.contains("*")
                || origins.stream().anyMatch(o -> !(o.startsWith("https://") || o.startsWith("http://")))) {
            throw new IllegalStateException(
                    "CORS_ALLOWED_ORIGINS debe contener orígenes HTTP(S) explícitos y no admite comodines");
        }
        config.setAllowedOrigins(origins);

        config.setAllowedMethods(List.of(
                "GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"
        ));

        config.setAllowedHeaders(List.of(
                "Accept",
                "Content-Type",
                "Authorization",
                "X-Requested-With",
                JWTFilter.COMPANY_HEADER,
                SessionCookies.SLUG_HEADER,
                RequestTraceFilter.HEADER));

        config.setExposedHeaders(List.of(RequestTraceFilter.HEADER));

        config.setAllowCredentials(true);

        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public FilterRegistrationBean<JWTFilter> jwtFilterRegistration(JWTFilter filter) {
        return securityFilterRegistration(filter);
    }

    @Bean
    public FilterRegistrationBean<CookieSecurityFilter> cookieSecurityFilterRegistration(
            CookieSecurityFilter filter) {
        return securityFilterRegistration(filter);
    }

    @Bean
    public FilterRegistrationBean<BackupReportTokenFilter> backupReportTokenFilterRegistration(
            BackupReportTokenFilter filter) {
        return securityFilterRegistration(filter);
    }

    @Bean
    public FilterRegistrationBean<veterinaria.vargasvet.security.RateLimitFilter> rateLimitFilterRegistration(
            veterinaria.vargasvet.security.RateLimitFilter filter) {
        return securityFilterRegistration(filter);
    }

    @Bean
    public FilterRegistrationBean<RequestTraceFilter> requestTraceFilterRegistration(RequestTraceFilter filter) {
        return securityFilterRegistration(filter);
    }

    private <T extends jakarta.servlet.Filter> FilterRegistrationBean<T> securityFilterRegistration(T filter) {
        FilterRegistrationBean<T> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public PasswordEncoder passwordEncoder(
            @org.springframework.beans.factory.annotation.Value("${security.bcrypt-strength:12}") int strength,
            @org.springframework.beans.factory.annotation.Value("${security.bcrypt-max-concurrent:0}") int concurrenciaConfigurada,
            @org.springframework.beans.factory.annotation.Value("${security.bcrypt-max-wait-ms:10000}") long esperaMaximaMs,
            @org.springframework.beans.factory.annotation.Value("${security.bcrypt-max-queue:64}") int maximoEnEspera) {
        if (strength < 10 || strength > 14) {
            throw new IllegalStateException("security.bcrypt-strength debe estar entre 10 y 14");
        }
        if (concurrenciaConfigurada < 0 || concurrenciaConfigurada > 64) {
            throw new IllegalStateException("security.bcrypt-max-concurrent debe estar entre 0 (automático) y 64");
        }
        if (esperaMaximaMs < 100 || esperaMaximaMs > 60_000) {
            throw new IllegalStateException("security.bcrypt-max-wait-ms debe estar entre 100 y 60000");
        }
        if (maximoEnEspera < 0 || maximoEnEspera > 10_000) {
            throw new IllegalStateException("security.bcrypt-max-queue debe estar entre 0 y 10000");
        }
        int concurrencia = concurrenciaConfigurada == 0
                ? Math.max(1, Runtime.getRuntime().availableProcessors())
                : concurrenciaConfigurada;
        org.slf4j.LoggerFactory.getLogger(WebSecurityConfig.class)
                .info("Contraseñas protegidas con BCrypt, factor de costo {}; verificaciones simultáneas: {}, "
                        + "espera máxima: {} ms, máximo en espera: {}",
                        strength, concurrencia, esperaMaximaMs, maximoEnEspera);
        return new veterinaria.vargasvet.security.CodificadorConLimiteDeConcurrencia(
                new BCryptPasswordEncoder(strength), concurrencia,
                java.time.Duration.ofMillis(esperaMaximaMs), maximoEnEspera);
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration config
    ) throws Exception {

        return config.getAuthenticationManager();
    }
}
