package veterinaria.vargasvet.ers.seguridad;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import veterinaria.vargasvet.ClaveDePrueba;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.RefreshToken;
import veterinaria.vargasvet.domain.entity.Role;
import veterinaria.vargasvet.domain.entity.SegundoFactorPlataforma;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.entity.UsuarioEmpresaCredencial;
import veterinaria.vargasvet.domain.entity.UsuarioPorRol;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.Mail;
import veterinaria.vargasvet.exception.RateLimitExceededException;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CodigoRecuperacionPlataformaRepository;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.repository.RefreshTokenRepository;
import veterinaria.vargasvet.repository.EnlaceSegundoFactorRepository;
import veterinaria.vargasvet.repository.RoleRepository;
import veterinaria.vargasvet.repository.SegundoFactorPlataformaRepository;
import veterinaria.vargasvet.repository.UsuarioEmpresaCredencialRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.AccountLockoutService;
import veterinaria.vargasvet.security.CifradoSegundoFactor;
import veterinaria.vargasvet.security.RealtimeSubscriptionGuard;
import veterinaria.vargasvet.security.SharedRateLimitService;
import veterinaria.vargasvet.security.Totp;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.EmailService;
import veterinaria.vargasvet.service.NotificadorAccesoAnomalo;
import veterinaria.vargasvet.service.SegundoFactorPlataformaService;
import veterinaria.vargasvet.service.SessionSecurityService;
import veterinaria.vargasvet.util.AppClock;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DataJpaTest
class SegundoFactorPlataformaIntegrationTest {

    private static final String CLAVE = ClaveDePrueba.nueva();

    @Autowired private SegundoFactorPlataformaRepository factores;
    @Autowired private CodigoRecuperacionPlataformaRepository recuperacion;
    @Autowired private EnlaceSegundoFactorRepository enlaces;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private UsuarioEmpresaCredencialRepository credencialRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private RefreshTokenRepository refreshTokens;
    @Autowired private CompanyRepository companias;

    private final PasswordEncoder codificador = new BCryptPasswordEncoder(4);
    private final CifradoSegundoFactor cifrado = new CifradoSegundoFactor(
            java.util.Base64.getEncoder().encodeToString(new byte[32]), "sin-uso", null);
    private AccountLockoutService bloqueo;
    private SharedRateLimitService limite;
    private EmailService correo;
    private NotificadorAccesoAnomalo avisos;
    private SegundoFactorPlataformaService servicio;
    private int secuencia;

    @BeforeEach
    void preparar() {
        bloqueo = mock(AccountLockoutService.class);
        limite = mock(SharedRateLimitService.class);
        correo = mock(EmailService.class);
        avisos = mock(NotificadorAccesoAnomalo.class);
        when(correo.createMail(anyString(), anyString(), any())).thenAnswer(invocacion -> {
            Mail mail = new Mail();
            mail.setTo(invocacion.getArgument(0));
            mail.setSubject(invocacion.getArgument(1));
            mail.setModel(invocacion.getArgument(2));
            return mail;
        });
        servicio = new SegundoFactorPlataformaService(factores, recuperacion, enlaces, cifrado, usuarioRepository,
                credencialRepository, codificador, bloqueo, limite, mock(AuditLogService.class), correo,
                new SessionSecurityService(usuarioRepository, refreshTokens, credencialRepository,
                        mock(RealtimeSubscriptionGuard.class)),
                avisos);
        ReflectionTestUtils.setField(servicio, "appUrl", "http://localhost:4200");
        ReflectionTestUtils.setField(servicio, "emisor", "SoftVet");
        ReflectionTestUtils.setField(servicio, "vigenciaDelEnlaceEnMinutos", 30L);
    }

    private Usuario cuenta(RolePurpose proposito) {
        secuencia++;
        Role rol = new Role();
        rol.setName("ROL_SF_" + secuencia + "_" + System.nanoTime());
        rol.setScope(proposito == RolePurpose.PLATFORM_ADMIN ? RoleScope.PLATFORM : RoleScope.STAFF);
        rol.setPurpose(proposito);
        rol = roleRepository.save(rol);

        Usuario usuario = new Usuario();
        usuario.setUsername("sf-" + secuencia + "-" + System.nanoTime());
        usuario.setEmail("sf" + secuencia + "@plataforma.test");
        usuario.setNombre("Cuenta");
        usuario.setActivo(true);
        usuario.setEmailVerified(true);
        UsuarioPorRol asignacion = new UsuarioPorRol();
        asignacion.setUsuario(usuario);
        asignacion.setRol(rol);
        usuario.getUsuariosPorRol().add(asignacion);
        usuario = usuarioRepository.saveAndFlush(usuario);

        UsuarioEmpresaCredencial credencial = new UsuarioEmpresaCredencial();
        credencial.setUsuario(usuario);
        credencial.setPassword(codificador.encode(CLAVE));
        credencial.setPasswordChanged(true);
        credencial.setCreatedAt(AppClock.now());
        credencialRepository.saveAndFlush(credencial);
        return usuario;
    }

    private String enlaceEnviadoA(Usuario usuario) {
        servicio.solicitarEnlace(usuario.getUsername());
        ArgumentCaptor<Mail> enviado = ArgumentCaptor.forClass(Mail.class);
        verify(correo, atLeastOnce()).sendEmailWithRetry(enviado.capture(), eq("email/segundo-factor-enlace-template"));
        String url = (String) enviado.getValue().getModel().get("enlace");
        assertThat(url).contains("/admin/segundo-factor#token=");
        return url.substring(url.indexOf("#token=") + "#token=".length());
    }

    private long ultimoPasoUsado(Integer usuarioId) {
        return factores.findById(usuarioId).orElseThrow().getUltimoPaso();
    }

    private static String codigoActual(String secretoBase32) {
        return Totp.codigo(Totp.decodificarBase32(secretoBase32), Totp.pasoDe(AppClock.instantNow()));
    }

    private record Activada(Usuario usuario, String secreto, List<String> recuperacion) {
    }

    private Activada activar() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);
        SegundoFactorPlataformaService.InicioDeEnrolamiento inicio = servicio.iniciar(token, CLAVE);
        List<String> codigos = servicio.confirmar(token, CLAVE, codigoActual(inicio.secreto()));
        return new Activada(usuario, inicio.secreto(), codigos);
    }

    @Test
    void unaCuentaSinSegundoFactorNoPasaConNingunCodigo() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);

        assertThat(servicio.verificar(usuario.getId(), "123456")).isFalse();
        assertThat(servicio.verificar(usuario.getId(), "ABCDE-FGHJK")).isFalse();
        assertThat(servicio.verificar(usuario.getId(), null)).isFalse();
    }

    @Test
    void elEnlaceSoloSeEnviaALaCuentaDePlataformaSinSegundoFactor() {
        Usuario clinica = cuenta(RolePurpose.COMPANY_ADMIN);

        servicio.solicitarEnlace(clinica.getUsername());
        servicio.solicitarEnlace("no-existe");
        servicio.solicitarEnlace("   ");

        verify(correo, never()).sendEmailWithRetry(any(), anyString());
        assertThat(enlaces.count()).isZero();
    }

    @Test
    void unaCuentaConSegundoFactorActivoNoRecibeOtroEnlace() {
        Activada activada = activar();

        servicio.solicitarEnlace(activada.usuario().getUsername());

        verify(correo, times(1)).sendEmailWithRetry(any(), anyString());
    }

    @Test
    void laSolicitudRespetaElLimiteDePeticiones() {
        doThrow(new RateLimitExceededException(java.time.Duration.ofMinutes(15)))
                .when(limite).enforce(eq("segundo-factor-enlace"), anyString(), eq(3), any());

        assertThatThrownBy(() -> servicio.solicitarEnlace("cualquiera"))
                .isInstanceOf(RateLimitExceededException.class);
        verify(correo, never()).sendEmailWithRetry(any(), anyString());
    }

    @Test
    void elEnrolamientoCompletoActivaElFactorYEntregaDiezCodigosDeRecuperacion() {
        Activada activada = activar();

        assertThat(activada.recuperacion()).hasSize(10).doesNotHaveDuplicates()
                .allMatch(codigo -> codigo.matches("[A-HJ-NP-Z2-9]{5}-[A-HJ-NP-Z2-9]{5}"));
        assertThat(factores.findById(activada.usuario().getId())).get()
                .extracting(SegundoFactorPlataforma::isActivo).isEqualTo(true);
    }

    @Test
    void elSecretoYLosCodigosSeGuardanSinTextoClaro() {
        Activada activada = activar();

        String guardado = factores.findById(activada.usuario().getId()).orElseThrow().getSecretoCifrado();

        assertThat(guardado).doesNotContain(activada.secreto());
        assertThat(recuperacion.findAll()).hasSize(10).allSatisfy(fila -> {
            assertThat(fila.getCodigoHash()).hasSize(64);
            assertThat(activada.recuperacion()).noneMatch(c -> c.replace("-", "").equals(fila.getCodigoHash()));
        });
    }

    @Test
    void elCodigoDeLaAppSoloSirveUnaVez() {
        Activada activada = activar();
        Integer id = activada.usuario().getId();
        long paso = ultimoPasoUsado(id);
        byte[] secreto = Totp.decodificarBase32(activada.secreto());

        assertThat(servicio.verificar(id, Totp.codigo(secreto, paso))).as("el del paso ya usado al confirmar").isFalse();
        assertThat(servicio.verificar(id, Totp.codigo(secreto, paso + 1))).as("el siguiente").isTrue();
        assertThat(servicio.verificar(id, Totp.codigo(secreto, paso + 1))).as("el mismo otra vez").isFalse();
    }

    @Test
    void unCodigoAnteriorAlUltimoUsadoNoSeAcepta() {
        Activada activada = activar();
        Integer id = activada.usuario().getId();
        long paso = ultimoPasoUsado(id);
        byte[] secreto = Totp.decodificarBase32(activada.secreto());
        assertThat(servicio.verificar(id, Totp.codigo(secreto, paso + 1))).isTrue();

        assertThat(servicio.verificar(id, Totp.codigo(secreto, paso - 1))).isFalse();
    }

    @Test
    void elCodigoDeLaAppAceptaEspaciosComoLosMuestraLaApp() {
        Activada activada = activar();
        long paso = ultimoPasoUsado(activada.usuario().getId());
        String siguiente = Totp.codigo(Totp.decodificarBase32(activada.secreto()), paso + 1);

        assertThat(servicio.verificar(activada.usuario().getId(), siguiente.substring(0, 3) + " " + siguiente.substring(3)))
                .isTrue();
    }

    @Test
    void cadaCodigoDeRecuperacionSirveUnaSolaVezConOSinGuionYEnMinusculas() {
        Activada activada = activar();
        Integer id = activada.usuario().getId();
        String primero = activada.recuperacion().get(0);
        String segundo = activada.recuperacion().get(1);

        assertThat(servicio.verificar(id, primero)).isTrue();
        assertThat(servicio.verificar(id, primero)).isFalse();
        assertThat(servicio.verificar(id, segundo.replace("-", "").toLowerCase())).isTrue();
        assertThat(servicio.verificar(id, "AAAAA-AAAAA")).isFalse();
    }

    @Test
    void activarElSegundoFactorAvisaUnaVezAlAdministradorDeLaPlataforma() {
        Activada activada = activar();

        verify(avisos, times(1)).avisarAlAdministradorDeLaPlataforma(
                eq(activada.usuario()), eq("segundo factor activado"), anyString());
    }

    @Test
    void usarUnCodigoDeRecuperacionAvisaConLosQueQuedan() {
        Activada activada = activar();
        org.mockito.Mockito.clearInvocations(avisos);

        assertThat(servicio.verificar(activada.usuario().getId(), activada.recuperacion().get(0))).isTrue();

        verify(avisos, times(1)).avisarAlAdministradorDeLaPlataforma(
                any(), eq("código de recuperación usado"), org.mockito.ArgumentMatchers.contains("restantes: 9"));
    }

    @Test
    void entrarConElCodigoDeLaAppNoEnviaNingunAviso() {
        Activada activada = activar();
        Integer id = activada.usuario().getId();
        long paso = ultimoPasoUsado(id);
        org.mockito.Mockito.clearInvocations(avisos);

        assertThat(servicio.verificar(id, Totp.codigo(Totp.decodificarBase32(activada.secreto()), paso + 1))).isTrue();
        assertThat(servicio.verificar(id, "123456")).isFalse();
        assertThat(servicio.verificar(id, "AAAAA-AAAAA")).isFalse();

        org.mockito.Mockito.verifyNoInteractions(avisos);
    }

    @Test
    void siElAvisoFallaElCodigoDeRecuperacionIgualSeConsume() {
        Activada activada = activar();
        doThrow(new RuntimeException("sin correo")).when(avisos).avisarAlAdministradorDeLaPlataforma(any(), anyString(), anyString());
        Integer id = activada.usuario().getId();

        assertThat(servicio.verificar(id, activada.recuperacion().get(0))).isTrue();
        assertThat(servicio.verificar(id, activada.recuperacion().get(0))).isFalse();
    }

    @Test
    void losCodigosDeRecuperacionNoSirvenEnOtraCuenta() {
        Activada una = activar();
        Activada otra = activar();

        assertThat(servicio.verificar(otra.usuario().getId(), una.recuperacion().get(0))).isFalse();
        assertThat(servicio.verificar(una.usuario().getId(), una.recuperacion().get(0))).isTrue();
    }

    @Test
    void unEnlaceNoSirveDosVecesNiParaOtraCuenta() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);
        SegundoFactorPlataformaService.InicioDeEnrolamiento inicio = servicio.iniciar(token, CLAVE);
        servicio.confirmar(token, CLAVE, codigoActual(inicio.secreto()));

        assertThatThrownBy(() -> servicio.iniciar(token, CLAVE)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> servicio.confirmar(token, CLAVE, "123456")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void unEnlaceVencidoOInventadoNoSirve() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);
        var enlace = enlaces.findAll().get(0);
        enlace.setExpiraAt(AppClock.now().minusMinutes(1));
        enlaces.saveAndFlush(enlace);

        assertThatThrownBy(() -> servicio.iniciar(token, CLAVE)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> servicio.iniciar("inventado", CLAVE)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void unaContrasenaIncorrectaSumaUnIntentoYNoCreaSecreto() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);

        assertThatThrownBy(() -> servicio.iniciar(token, ClaveDePrueba.nueva()))
                .isInstanceOf(BadCredentialsException.class);

        verify(bloqueo).registerFailedAttempt("platform:account:" + usuario.getId());
        assertThat(factores.findById(usuario.getId())).isEmpty();
        assertThat(servicio.iniciar(token, CLAVE).secreto()).isNotBlank();
    }

    @Test
    void unaCuentaBloqueadaNoPuedeEnrolar() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);
        doThrow(new BadCredentialsException("Credenciales inválidas"))
                .when(bloqueo).assertNotLocked("platform:account:" + usuario.getId());

        assertThatThrownBy(() -> servicio.iniciar(token, CLAVE)).isInstanceOf(BadCredentialsException.class);
        assertThat(factores.findById(usuario.getId())).isEmpty();
    }

    @Test
    void unCodigoIncorrectoAlConfirmarSumaUnIntentoYNoActiva() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);
        SegundoFactorPlataformaService.InicioDeEnrolamiento inicio = servicio.iniciar(token, CLAVE);
        String malo = Totp.codigo(Totp.decodificarBase32(inicio.secreto()), Totp.pasoDe(AppClock.instantNow()) + 40);

        assertThatThrownBy(() -> servicio.confirmar(token, CLAVE, malo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("código no es correcto");

        verify(bloqueo).registerFailedAttempt("platform:account:" + usuario.getId());
        assertThat(factores.findById(usuario.getId())).get().extracting(SegundoFactorPlataforma::isActivo).isEqualTo(false);
        assertThat(recuperacion.count()).isZero();
        assertThat(servicio.verificar(usuario.getId(), codigoActual(inicio.secreto()))).as("pendiente no sirve para entrar").isFalse();
    }

    @Test
    void confirmarSinHaberEscaneadoElCodigoQrNoActivaNada() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);

        assertThatThrownBy(() -> servicio.confirmar(token, CLAVE, "123456")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void iniciarDeNuevoReemplazaElSecretoPendiente() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);

        String primero = servicio.iniciar(token, CLAVE).secreto();
        String segundo = servicio.iniciar(token, CLAVE).secreto();

        assertThat(segundo).isNotEqualTo(primero);
        assertThatThrownBy(() -> servicio.confirmar(token, CLAVE, codigoActual(primero)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(servicio.confirmar(token, CLAVE, codigoActual(segundo))).hasSize(10);
    }

    @Test
    void unEnlaceNuevoInvalidaElAnterior() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        servicio.solicitarEnlace(usuario.getUsername());
        servicio.solicitarEnlace(usuario.getUsername());

        assertThat(enlaces.count()).isEqualTo(1);
    }

    @Test
    void elUriDelQrLlevaElEmisorYLaCuenta() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);
        String token = enlaceEnviadoA(usuario);

        SegundoFactorPlataformaService.InicioDeEnrolamiento inicio = servicio.iniciar(token, CLAVE);

        assertThat(inicio.uri()).startsWith("otpauth://totp/").contains("secret=" + inicio.secreto())
                .contains("algorithm=SHA1&digits=6&period=30");
    }

    @Test
    void exigirCodigoDejaPasarSoloUnCodigoCorrectoYLoGastaUnaVez() {
        Activada activada = activar();
        Integer id = activada.usuario().getId();
        String recuperacionUno = activada.recuperacion().get(0);

        servicio.exigirCodigo(id, recuperacionUno);

        assertThatThrownBy(() -> servicio.exigirCodigo(id, recuperacionUno))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no es correcto");
        verify(bloqueo, times(1)).registerFailedAttempt("platform:account:" + id);
    }

    @Test
    void exigirCodigoSinCodigoNoSumaIntentoPeroConCodigoIncorrectoSi() {
        Activada activada = activar();
        Integer id = activada.usuario().getId();

        assertThatThrownBy(() -> servicio.exigirCodigo(id, "  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.exigirCodigo(id, null)).isInstanceOf(IllegalArgumentException.class);
        verify(bloqueo, never()).registerFailedAttempt(anyString());

        assertThatThrownBy(() -> servicio.exigirCodigo(id, "000000")).isInstanceOf(IllegalArgumentException.class);
        verify(bloqueo).registerFailedAttempt("platform:account:" + id);
    }

    @Test
    void exigirCodigoSinSegundoFactorActivoSeRechaza() {
        Usuario usuario = cuenta(RolePurpose.PLATFORM_ADMIN);

        assertThatThrownBy(() -> servicio.exigirCodigo(usuario.getId(), "123456"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("segundo factor");
        verify(bloqueo, never()).registerFailedAttempt(anyString());
    }

    @Test
    void exigirCodigoEnUnaCuentaBloqueadaNoEvaluaElCodigo() {
        Activada activada = activar();
        Integer id = activada.usuario().getId();
        doThrow(new BadCredentialsException("Credenciales inválidas")).when(bloqueo).assertNotLocked("platform:account:" + id);

        assertThatThrownBy(() -> servicio.exigirCodigo(id, activada.recuperacion().get(0)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Demasiados intentos");
        doNothing().when(bloqueo).assertNotLocked(anyString());
        assertThat(servicio.verificar(id, activada.recuperacion().get(0))).as("el código no se gastó").isTrue();
    }

    @Test
    void soloLasCuentasConRolDePlataformaExigenElCodigoEnAccionesSensibles() {
        assertThat(servicio.esCuentaDePlataforma(cuenta(RolePurpose.PLATFORM_ADMIN))).isTrue();
        assertThat(servicio.esCuentaDePlataforma(cuenta(RolePurpose.COMPANY_ADMIN))).isFalse();
    }

    private RefreshToken sesionAbierta(Usuario usuario, Company empresa) {
        RefreshToken token = RefreshToken.builder()
                .tokenHash("hash-" + System.nanoTime() + "-" + secuencia++)
                .familyId(java.util.UUID.randomUUID().toString())
                .usuario(usuario)
                .company(empresa)
                .expiryDate(AppClock.instantNow().plusSeconds(3600))
                .sessionStartedAt(AppClock.instantNow())
                .build();
        return refreshTokens.saveAndFlush(token);
    }

    private Company clinica() {
        Company empresa = new Company();
        empresa.setName("Clínica " + secuencia);
        empresa.setSlug("clinica-sf-" + secuencia++ + "-" + System.nanoTime());
        return companias.saveAndFlush(empresa);
    }

    @Test
    void alActivarElFactorSeCierranSoloLasSesionesDePlataformaDeEsaCuenta() {
        Usuario plataforma = cuenta(RolePurpose.PLATFORM_ADMIN);
        Usuario otraPlataforma = cuenta(RolePurpose.PLATFORM_ADMIN);
        Company empresa = clinica();
        UsuarioEmpresaCredencial credencialDeClinica = new UsuarioEmpresaCredencial();
        credencialDeClinica.setUsuario(plataforma);
        credencialDeClinica.setCompany(empresa);
        credencialDeClinica.setPassword(codificador.encode(CLAVE));
        credencialDeClinica.setPasswordChanged(true);
        credencialDeClinica.setCreatedAt(AppClock.now());
        credencialRepository.saveAndFlush(credencialDeClinica);
        RefreshToken deLaPlataforma = sesionAbierta(plataforma, null);
        RefreshToken deLaClinica = sesionAbierta(plataforma, empresa);
        RefreshToken deOtraCuenta = sesionAbierta(otraPlataforma, null);

        String token = enlaceEnviadoA(plataforma);
        SegundoFactorPlataformaService.InicioDeEnrolamiento inicio = servicio.iniciar(token, CLAVE);
        assertThat(refreshTokens.findById(deLaPlataforma.getId()).orElseThrow().getRevokedAt())
                .as("iniciar todavía no cierra nada").isNull();
        servicio.confirmar(token, CLAVE, codigoActual(inicio.secreto()));

        assertThat(refreshTokens.findById(deLaPlataforma.getId()).orElseThrow().getRevokedAt()).isNotNull();
        assertThat(refreshTokens.findById(deLaClinica.getId()).orElseThrow().getRevokedAt()).isNull();
        assertThat(refreshTokens.findById(deOtraCuenta.getId()).orElseThrow().getRevokedAt()).isNull();
        assertThat(credencialRepository.findByUsuarioIdAndCompanyIsNull(plataforma.getId()).orElseThrow()
                .getCredentialsVersion()).isEqualTo(1L);
        assertThat(credencialRepository.findByUsuarioIdAndCompanyId(plataforma.getId(), empresa.getId()).orElseThrow()
                .getCredentialsVersion()).isZero();
        assertThat(credencialRepository.findByUsuarioIdAndCompanyIsNull(otraPlataforma.getId()).orElseThrow()
                .getCredentialsVersion()).isZero();
    }

    @Test
    void conUnCodigoIncorrectoAlConfirmarNoSeCierraNingunaSesion() {
        Usuario plataforma = cuenta(RolePurpose.PLATFORM_ADMIN);
        RefreshToken abierta = sesionAbierta(plataforma, null);
        String token = enlaceEnviadoA(plataforma);
        SegundoFactorPlataformaService.InicioDeEnrolamiento inicio = servicio.iniciar(token, CLAVE);
        String malo = Totp.codigo(Totp.decodificarBase32(inicio.secreto()), Totp.pasoDe(AppClock.instantNow()) + 40);

        assertThatThrownBy(() -> servicio.confirmar(token, CLAVE, malo)).isInstanceOf(IllegalArgumentException.class);

        assertThat(refreshTokens.findById(abierta.getId()).orElseThrow().getRevokedAt()).isNull();
        assertThat(credencialRepository.findByUsuarioIdAndCompanyIsNull(plataforma.getId()).orElseThrow()
                .getCredentialsVersion()).isZero();
    }
}
