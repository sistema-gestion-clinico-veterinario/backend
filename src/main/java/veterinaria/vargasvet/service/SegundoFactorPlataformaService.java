package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.CodigoRecuperacionPlataforma;
import veterinaria.vargasvet.domain.entity.EnlaceSegundoFactor;
import veterinaria.vargasvet.domain.entity.SegundoFactorPlataforma;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.entity.UsuarioEmpresaCredencial;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CodigoRecuperacionPlataformaRepository;
import veterinaria.vargasvet.repository.EnlaceSegundoFactorRepository;
import veterinaria.vargasvet.repository.SegundoFactorPlataformaRepository;
import veterinaria.vargasvet.repository.UsuarioEmpresaCredencialRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.AccountLockoutService;
import veterinaria.vargasvet.security.AuthenticationAttemptKey;
import veterinaria.vargasvet.security.CifradoSegundoFactor;
import veterinaria.vargasvet.security.SecurityTokenUtils;
import veterinaria.vargasvet.security.SharedRateLimitService;
import veterinaria.vargasvet.security.Totp;
import veterinaria.vargasvet.util.AppClock;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;

@Slf4j
@Service
@RequiredArgsConstructor
public class SegundoFactorPlataformaService {

    public static final int CODIGOS_DE_RECUPERACION = 10;

    private static final int VENTANA_DE_PASOS = 1;
    private static final int LARGO_DEL_CODIGO_DE_RECUPERACION = 10;
    private static final String ALFABETO_DE_RECUPERACION = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final String ROL_DE_AUDITORIA = "ROLE_SUPER_ADMIN";
    private static final String MODULO_DE_AUDITORIA = "Seguridad";
    private static final String CREDENCIALES_INVALIDAS = "Credenciales inválidas";
    private static final SecureRandom AZAR = new SecureRandom();

    public record InicioDeEnrolamiento(String secreto, String uri) {
    }

    private final SegundoFactorPlataformaRepository factores;
    private final CodigoRecuperacionPlataformaRepository recuperacion;
    private final EnlaceSegundoFactorRepository enlaces;
    private final CifradoSegundoFactor cifrado;
    private final UsuarioRepository usuarioRepository;
    private final UsuarioEmpresaCredencialRepository credencialRepository;
    private final PasswordEncoder passwordEncoder;
    private final AccountLockoutService accountLockoutService;
    private final SharedRateLimitService sharedRateLimitService;
    private final AuditLogService auditLogService;
    private final EmailService emailService;
    private final SessionSecurityService sessionSecurityService;
    private final NotificadorAccesoAnomalo notificadorAccesoAnomalo;

    @Value("${app.url:}")
    private String appUrl;

    @Value("${app.segundo-factor.emisor:SoftVet}")
    private String emisor;

    @Value("${security.segundo-factor-link-validity-minutes:30}")
    private long vigenciaDelEnlaceEnMinutos;

    public boolean esCuentaDePlataforma(Usuario usuario) {
        return esAdministradorDePlataforma(usuario);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void exigirCodigo(Integer usuarioId, String codigo) {
        String clave = AuthenticationAttemptKey.forPlatformAccount(usuarioId);
        try {
            accountLockoutService.assertNotLocked(clave);
        } catch (BadCredentialsException ex) {
            throw new IllegalStateException(
                    "Demasiados intentos fallidos. Espera unos minutos antes de intentarlo de nuevo");
        }
        if (!tieneFactorActivo(usuarioId)) {
            throw new IllegalStateException(
                    "Activa primero el segundo factor de esta cuenta para poder realizar esta acción");
        }
        if (codigo == null || codigo.isBlank()) {
            throw new IllegalArgumentException("Ingresa el código de verificación de tu aplicación autenticadora");
        }
        if (!verificar(usuarioId, codigo)) {
            accountLockoutService.registerFailedAttempt(clave);
            throw new IllegalArgumentException("El código de verificación no es correcto");
        }
    }

    @Transactional
    public boolean verificar(Integer usuarioId, String codigo) {
        String limpio = normalizar(codigo);
        SegundoFactorPlataforma factor = factores.findById(usuarioId)
                .filter(SegundoFactorPlataforma::isActivo)
                .orElse(null);
        if (factor == null || limpio.isEmpty()) {
            return false;
        }
        if (limpio.length() == Totp.DIGITOS && limpio.chars().allMatch(Character::isDigit)) {
            return aceptarCodigoDeLaApp(factor, limpio);
        }
        return aceptarCodigoDeRecuperacion(usuarioId, limpio);
    }

    @Transactional
    public void solicitarEnlace(String username) {
        String identificador = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        sharedRateLimitService.enforce("segundo-factor-enlace", identificador, 3, Duration.ofMinutes(15));

        Usuario usuario = usuarioRepository.findByUsernameAndCompanyIsNull(identificador).orElse(null);
        if (usuario == null || !usuario.isActivo() || !usuario.isEmailVerified() || usuario.getEmail() == null
                || !esAdministradorDePlataforma(usuario) || tieneFactorActivo(usuario.getId())) {
            return;
        }

        LocalDateTime ahora = AppClock.now();
        enlaces.deleteByExpiraAtBefore(ahora.minusDays(1));
        enlaces.deleteByUsuarioId(usuario.getId());
        enlaces.flush();

        String token = SecurityTokenUtils.generate();
        EnlaceSegundoFactor enlace = new EnlaceSegundoFactor();
        enlace.setTokenHash(SecurityTokenUtils.hash(token));
        enlace.setUsuarioId(usuario.getId());
        enlace.setExpiraAt(ahora.plusMinutes(vigenciaDelEnlaceEnMinutos));
        enlaces.save(enlace);

        enviarEnlace(usuario, token);
        auditar(usuario.getId(), "SOLICITAR_ENLACE_SEGUNDO_FACTOR",
                "Se envió al correo el enlace para activar el segundo factor");
    }

    @Transactional
    public InicioDeEnrolamiento iniciar(String token, String password) {
        Usuario usuario = usuarioDelEnlace(token, password);

        byte[] secreto = Totp.secretoNuevo();
        String base32 = Totp.codificarBase32(secreto);
        SegundoFactorPlataforma factor = factores.findById(usuario.getId()).orElseGet(SegundoFactorPlataforma::new);
        factor.setUsuarioId(usuario.getId());
        factor.setSecretoCifrado(cifrado.cifrar(base32, contexto(usuario.getId())));
        factor.setActivo(false);
        factor.setUltimoPaso(0);
        factor.setCreadoAt(AppClock.now());
        factor.setActivadoAt(null);
        factores.save(factor);

        return new InicioDeEnrolamiento(base32, Totp.uri(emisor, usuario.getUsername(), secreto));
    }

    @Transactional
    public List<String> confirmar(String token, String password, String codigo) {
        Usuario usuario = usuarioDelEnlace(token, password);
        String clave = AuthenticationAttemptKey.forPlatformAccount(usuario.getId());

        SegundoFactorPlataforma factor = factores.findById(usuario.getId()).orElse(null);
        if (factor == null || factor.isActivo()) {
            throw new IllegalStateException("Primero escanea el código QR para generar tu clave");
        }
        OptionalLong paso = Totp.pasoAceptado(secretoDe(factor), normalizar(codigo), AppClock.instantNow(), VENTANA_DE_PASOS);
        if (paso.isEmpty()) {
            accountLockoutService.registerFailedAttempt(clave);
            throw new IllegalArgumentException(
                    "El código no es correcto. Comprueba que la hora de tu teléfono sea automática e inténtalo de nuevo");
        }
        LocalDateTime ahora = AppClock.now();
        if (enlaces.consumir(SecurityTokenUtils.hash(token), ahora) != 1) {
            throw new ResourceNotFoundException("El enlace es inválido o venció. Solicita uno nuevo");
        }

        factor.setActivo(true);
        factor.setActivadoAt(ahora);
        factor.setUltimoPaso(paso.getAsLong());
        factores.save(factor);

        credencialRepository.findByUsuarioIdAndCompanyIsNull(usuario.getId())
                .ifPresent(sessionSecurityService::invalidarSesionesDePlataforma);

        List<String> codigos = generarCodigosDeRecuperacion(usuario.getId(), ahora);
        auditar(usuario.getId(), "ACTIVAR_SEGUNDO_FACTOR", "Se activó el segundo factor de la cuenta de plataforma");
        avisar(usuario, "segundo factor activado",
                "Se activó el segundo factor de esta cuenta de plataforma y se cerraron sus sesiones abiertas.");
        return codigos;
    }

    private boolean aceptarCodigoDeLaApp(SegundoFactorPlataforma factor, String codigo) {
        OptionalLong paso = Totp.pasoAceptado(secretoDe(factor), codigo, AppClock.instantNow(), VENTANA_DE_PASOS);
        return paso.isPresent() && factores.reclamarPaso(factor.getUsuarioId(), paso.getAsLong()) == 1;
    }

    private boolean aceptarCodigoDeRecuperacion(Integer usuarioId, String codigo) {
        if (codigo.length() != LARGO_DEL_CODIGO_DE_RECUPERACION) {
            return false;
        }
        boolean usado = recuperacion.marcarUsado(usuarioId, cifrado.huella(codigo), AppClock.now()) == 1;
        if (usado) {
            long restantes = recuperacion.countByUsuarioIdAndUsadoAtIsNull(usuarioId);
            auditar(usuarioId, "USAR_CODIGO_RECUPERACION",
                    "Se usó un código de recuperación del segundo factor; quedan " + restantes);
            usuarioRepository.findById(usuarioId).ifPresent(usuario -> avisar(usuario, "código de recuperación usado",
                    "Se usó un código de recuperación en lugar del código de la aplicación autenticadora. Códigos restantes: "
                            + restantes + "."));
        }
        return usado;
    }

    private void avisar(Usuario usuario, String titulo, String detalle) {
        try {
            notificadorAccesoAnomalo.avisarAlAdministradorDeLaPlataforma(usuario, titulo, detalle);
        } catch (RuntimeException ex) {
            log.warn("No se pudo enviar el aviso del segundo factor: {}", ex.getClass().getSimpleName());
        }
    }

    private Usuario usuarioDelEnlace(String token, String password) {
        EnlaceSegundoFactor enlace = enlaces.findVigente(SecurityTokenUtils.hash(token), AppClock.now())
                .orElseThrow(() -> new ResourceNotFoundException("El enlace es inválido o venció. Solicita uno nuevo"));
        Usuario usuario = usuarioRepository.findById(enlace.getUsuarioId())
                .orElseThrow(() -> new ResourceNotFoundException("El enlace es inválido o venció. Solicita uno nuevo"));

        String clave = AuthenticationAttemptKey.forPlatformAccount(usuario.getId());
        accountLockoutService.assertNotLocked(clave);
        if (!usuario.isActivo() || !usuario.isEmailVerified() || !esAdministradorDePlataforma(usuario)
                || tieneFactorActivo(usuario.getId())) {
            throw new ResourceNotFoundException("El enlace es inválido o venció. Solicita uno nuevo");
        }
        String hash = credencialRepository.findByUsuarioIdAndCompanyIsNull(usuario.getId())
                .map(UsuarioEmpresaCredencial::getPassword)
                .orElse(null);
        if (hash == null || !passwordEncoder.matches(password, hash)) {
            accountLockoutService.registerFailedAttempt(clave);
            throw new BadCredentialsException(CREDENCIALES_INVALIDAS);
        }
        return usuario;
    }

    private List<String> generarCodigosDeRecuperacion(Integer usuarioId, LocalDateTime ahora) {
        recuperacion.deleteByUsuarioId(usuarioId);
        recuperacion.flush();
        List<String> mostrados = new ArrayList<>();
        for (int i = 0; i < CODIGOS_DE_RECUPERACION; i++) {
            StringBuilder codigo = new StringBuilder();
            for (int j = 0; j < LARGO_DEL_CODIGO_DE_RECUPERACION; j++) {
                codigo.append(ALFABETO_DE_RECUPERACION.charAt(AZAR.nextInt(ALFABETO_DE_RECUPERACION.length())));
            }
            CodigoRecuperacionPlataforma fila = new CodigoRecuperacionPlataforma();
            fila.setUsuarioId(usuarioId);
            fila.setCodigoHash(cifrado.huella(codigo.toString()));
            fila.setCreadoAt(ahora);
            recuperacion.save(fila);
            mostrados.add(codigo.substring(0, 5) + "-" + codigo.substring(5));
        }
        return mostrados;
    }

    private void enviarEnlace(Usuario usuario, String token) {
        try {
            Map<String, Object> modelo = new HashMap<>();
            modelo.put("companyName", emisor);
            modelo.put("usuario", usuario.getUsername());
            modelo.put("enlace", appUrl + "/admin/segundo-factor#token=" + token);
            modelo.put("vigenciaMinutos", vigenciaDelEnlaceEnMinutos);
            emailService.sendEmailWithRetry(
                    emailService.createMail(usuario.getEmail(), "Activa el segundo factor - " + emisor, modelo),
                    "email/segundo-factor-enlace-template");
        } catch (RuntimeException ex) {
            log.warn("No se pudo preparar el correo del segundo factor: {}", ex.getClass().getSimpleName());
        }
    }

    private boolean tieneFactorActivo(Integer usuarioId) {
        return factores.findById(usuarioId).map(SegundoFactorPlataforma::isActivo).orElse(false);
    }

    private boolean esAdministradorDePlataforma(Usuario usuario) {
        return usuario.getUsuariosPorRol().stream()
                .anyMatch(asignacion -> asignacion.getRol().getPurpose() == RolePurpose.PLATFORM_ADMIN);
    }

    private byte[] secretoDe(SegundoFactorPlataforma factor) {
        return Totp.decodificarBase32(cifrado.descifrar(factor.getSecretoCifrado(), contexto(factor.getUsuarioId())));
    }

    private static String contexto(Integer usuarioId) {
        return "segundo-factor:" + usuarioId;
    }

    private static String normalizar(String codigo) {
        return codigo == null ? "" : codigo.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    private void auditar(Integer usuarioId, String accion, String detalle) {
        auditLogService.log(usuarioId, ROL_DE_AUDITORIA, null, null, accion, MODULO_DE_AUDITORIA, detalle, null);
    }
}
