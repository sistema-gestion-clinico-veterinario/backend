package veterinaria.vargasvet.service;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import veterinaria.vargasvet.domain.entity.AuditLog;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.repository.AuditLogRepository;
import veterinaria.vargasvet.security.AccountLockoutService;
import veterinaria.vargasvet.security.ClientIpResolver;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AlertaAccesoAnomaloTest {

    private AuditLogRepository auditoria;
    private AccountLockoutService bloqueos;
    private ClientIpResolver ips;
    private NotificadorAccesoAnomalo notificador;
    private AuthenticationAuditService servicio;
    private Usuario ana;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void preparar() {
        auditoria = mock(AuditLogRepository.class);
        when(auditoria.save(any(AuditLog.class))).thenAnswer(i -> i.getArgument(0));
        bloqueos = mock(AccountLockoutService.class);
        when(bloqueos.maxFailedAttempts()).thenReturn(5);
        when(bloqueos.observationMinutes()).thenReturn(15);
        when(bloqueos.lockoutMinutes()).thenReturn(30);
        ips = mock(ClientIpResolver.class);
        when(ips.resolve(any())).thenReturn("203.0.113.7");
        notificador = mock(NotificadorAccesoAnomalo.class);
        PlatformTransactionManager transacciones = mock(PlatformTransactionManager.class);
        when(transacciones.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        ObjectProvider<HttpServletRequest> peticion = mock(ObjectProvider.class);
        when(peticion.getIfAvailable()).thenReturn(new MockHttpServletRequest());
        servicio = new AuthenticationAuditService(auditoria, mock(AuditRealtimePublisher.class), peticion, ips,
                bloqueos, transacciones, notificador);

        Company clinica = new Company();
        clinica.setId(7);
        clinica.setName("Clínica Patitas");
        ana = new Usuario();
        ana.setId(21);
        ana.setEmail("ana@clinica.test");
        ana.setNombre("Ana");
        ana.setApellido("Pérez");
        ana.setCompany(clinica);
    }

    private List<AuditLog> registrosGuardados() {
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditoria, org.mockito.Mockito.atLeast(0)).save(captor.capture());
        return captor.getAllValues();
    }

    private List<AuditLog> alertas() {
        return registrosGuardados().stream().filter(r -> r.getAction().startsWith("ALERTA_")).toList();
    }

    private void fallosDesdeLaIp(String... referencias) {
        List<String> detalles = java.util.Arrays.stream(referencias)
                .map(r -> "Intento de inicio de sesión rechazado (credenciales inválidas, referencia " + r + ").").toList();
        when(auditoria.detallesDeUnaIpDesde(eq("LOGIN_FALLIDO"), eq("203.0.113.7"), any(LocalDateTime.class), any()))
                .thenReturn(detalles);
    }

    @Test
    void alBloquearseUnaCuentaQuedaUnaAlertaIdentificableYSeAvisaAlAdministradorDeLaPlataforma() {
        when(bloqueos.registerFailedAttempt(anyString())).thenReturn(true);

        servicio.recordInvalidCredentials(ana, "ana@clinica.test", "clave");

        List<AuditLog> alertas = alertas();
        assertThat(alertas).hasSize(1);
        AuditLog alerta = alertas.get(0);
        assertThat(alerta.getAction()).isEqualTo("ALERTA_CUENTA_BLOQUEADA");
        assertThat(alerta.getModule()).isEqualTo("Seguridad");
        assertThat(alerta.getCompanyId()).isEqualTo(7);
        assertThat(alerta.getDetails()).contains("5 intentos fallidos", "15 minutos", "30 minutos")
                .doesNotContain("ana@clinica.test");
        verify(notificador).avisarAlAdministradorDeLaPlataforma(eq(ana), anyString(), anyString());
    }

    @Test
    void sinBloqueoNoHayAlertaDeCuenta() {
        when(bloqueos.registerFailedAttempt(anyString())).thenReturn(false);

        servicio.recordInvalidCredentials(ana, "ana@clinica.test", "clave");

        assertThat(alertas()).isEmpty();
        verify(notificador, never()).avisarAlAdministradorDeLaPlataforma(any(), anyString(), anyString());
    }

    @Test
    void unaCuentaInexistenteBloqueadaNoGeneraAlertaNiCorreo() {
        when(bloqueos.registerFailedAttempt(anyString())).thenReturn(true);

        servicio.recordInvalidCredentials(null, "nadie@clinica.test", "clave");

        assertThat(alertas()).isEmpty();
        verify(notificador, never()).avisarAlAdministradorDeLaPlataforma(any(), anyString(), anyString());
    }

    @Test
    void intentosContraVariasCuentasDesdeUnaMismaIpGeneranUnaAlerta() {
        fallosDesdeLaIp("aaaaaaaaaaaa", "bbbbbbbbbbbb", "cccccccccccc", "dddddddddddd", "eeeeeeeeeeee");

        servicio.recordInvalidCredentials(ana, "ana@clinica.test", "clave");

        List<AuditLog> alertas = alertas();
        assertThat(alertas).hasSize(1);
        assertThat(alertas.get(0).getAction()).isEqualTo("ALERTA_INTENTOS_DESDE_UNA_IP");
        assertThat(alertas.get(0).getDetails()).contains("5 cuentas distintas", "15 minutos");
        verify(notificador).avisarAlAdministradorDeLaPlataforma(eq(ana), anyString(), anyString());
    }

    @Test
    void laAlertaPorIpTambienAvisaCuandoElIntentoEsContraUnaCuentaInexistente() {
        fallosDesdeLaIp("aaaaaaaaaaaa", "bbbbbbbbbbbb", "cccccccccccc", "dddddddddddd", "eeeeeeeeeeee");

        servicio.recordInvalidCredentials(null, "nadie@clinica.test", "clave");

        assertThat(alertas()).extracting(AuditLog::getAction).containsExactly("ALERTA_INTENTOS_DESDE_UNA_IP");
        verify(notificador).avisarAlAdministradorDeLaPlataforma(eq(null), anyString(), anyString());
    }

    @Test
    void menosCuentasQueElUmbralNoGeneranAlerta() {
        fallosDesdeLaIp("aaaaaaaaaaaa", "bbbbbbbbbbbb", "cccccccccccc", "dddddddddddd");

        servicio.recordInvalidCredentials(ana, "ana@clinica.test", "clave");

        assertThat(alertas()).isEmpty();
    }

    @Test
    void variosIntentosContraLaMismaCuentaCuentanComoUna() {
        fallosDesdeLaIp("aaaaaaaaaaaa", "aaaaaaaaaaaa", "aaaaaaaaaaaa", "aaaaaaaaaaaa", "aaaaaaaaaaaa", "aaaaaaaaaaaa");

        servicio.recordInvalidCredentials(ana, "ana@clinica.test", "clave");

        assertThat(alertas()).isEmpty();
    }

    @Test
    void conUnaAlertaReciente_DeLaMismaIpNoSeRepite() {
        fallosDesdeLaIp("aaaaaaaaaaaa", "bbbbbbbbbbbb", "cccccccccccc", "dddddddddddd", "eeeeeeeeeeee");
        when(auditoria.existsByActionAndIpAddressAndTimestampGreaterThanEqual(
                eq("ALERTA_INTENTOS_DESDE_UNA_IP"), eq("203.0.113.7"), any(LocalDateTime.class))).thenReturn(true);

        servicio.recordInvalidCredentials(ana, "ana@clinica.test", "clave");

        assertThat(alertas()).isEmpty();
        verify(notificador, never()).avisarAlAdministradorDeLaPlataforma(any(), anyString(), anyString());
    }

    @Test
    void sinDireccionIpNoSeEvaluaElPatronPorIp() {
        when(ips.resolve(any())).thenReturn(null);

        servicio.recordInvalidCredentials(ana, "ana@clinica.test", "clave");

        verify(auditoria, never()).detallesDeUnaIpDesde(anyString(), anyString(), any(), any());
    }

    @Test
    void unFalloAlAvisarNoImpideRegistrarElIntentoFallido() {
        when(bloqueos.registerFailedAttempt(anyString())).thenReturn(true);
        doThrow(new IllegalStateException("correo caído")).when(notificador)
                .avisarAlAdministradorDeLaPlataforma(any(), anyString(), anyString());

        servicio.recordInvalidCredentials(ana, "ana@clinica.test", "clave");

        assertThat(registrosGuardados()).anyMatch(r -> r.getAction().equals("LOGIN_FALLIDO"));
    }
}
