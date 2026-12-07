package veterinaria.vargasvet.service;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.security.access.AccessDeniedException;
import veterinaria.vargasvet.domain.entity.AlertaDescargaMasiva;
import veterinaria.vargasvet.domain.enums.TipoDescarga;
import veterinaria.vargasvet.repository.AlertaDescargaMasivaRepository;
import veterinaria.vargasvet.repository.AuditLogRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.SecurityUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DescargasMasivasServiceTest {

    private final AuditLogRepository auditoria = mock(AuditLogRepository.class);
    private final AlertaDescargaMasivaRepository alertas = mock(AlertaDescargaMasivaRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final AuditLogService registro = mock(AuditLogService.class);
    private final DescargasMasivasService servicio =
            new DescargasMasivasService(auditoria, alertas, usuarios, registro, 30, 60);

    private void descargasEnLaVentana(long cantidad) {
        when(auditoria.countByUserIdAndActionInAndTimestampGreaterThanEqual(eq(7), anyCollection(), any(LocalDateTime.class)))
                .thenReturn(cantidad);
    }

    @Test
    void porDebajoDelUmbralNoGeneraAlerta() {
        descargasEnLaVentana(29);

        servicio.evaluar(7, 1);

        verify(alertas, never()).save(any());
        verify(registro, never()).log(anyString(), anyString(), anyString());
    }

    @Test
    void alLlegarAlUmbralCreaLaAlertaYLaDejaEnLaAuditoria() {
        descargasEnLaVentana(30);

        servicio.evaluar(7, 1);

        ArgumentCaptor<AlertaDescargaMasiva> captor = ArgumentCaptor.forClass(AlertaDescargaMasiva.class);
        verify(alertas).save(captor.capture());
        AlertaDescargaMasiva alerta = captor.getValue();
        assertThat(alerta.getUserId()).isEqualTo(7);
        assertThat(alerta.getCompanyId()).isEqualTo(1);
        assertThat(alerta.getDescargas()).isEqualTo(30);
        assertThat(alerta.getUmbral()).isEqualTo(30);
        assertThat(alerta.getVentanaMinutos()).isEqualTo(60);
        assertThat(alerta.getRevisadaAt()).isNull();
        ArgumentCaptor<String> detalle = ArgumentCaptor.forClass(String.class);
        verify(registro).log(eq(DescargasMasivasService.ACCION_ALERTA), eq("Seguridad"), detalle.capture());
        assertThat(detalle.getValue()).contains("la persona con ID 7").doesNotContain("@");
    }

    @Test
    void conUnaAlertaAbiertaLaActualizaSinDuplicarla() {
        descargasEnLaVentana(41);
        AlertaDescargaMasiva abierta = new AlertaDescargaMasiva();
        abierta.setDescargas(30);
        when(alertas.findFirstByCompanyIdAndUserIdAndRevisadaAtIsNullAndDetectadaAtGreaterThanEqualOrderByDetectadaAtDesc(
                eq(1), eq(7), any(LocalDateTime.class))).thenReturn(Optional.of(abierta));

        servicio.evaluar(7, 1);

        assertThat(abierta.getDescargas()).isEqualTo(41);
        verify(alertas).save(abierta);
        verify(registro, never()).log(anyString(), anyString(), anyString());
    }

    @Test
    void sinEmpresaOSinUsuarioNoEvaluaNada() {
        servicio.evaluar(null, 1);
        servicio.evaluar(7, null);

        verify(auditoria, never()).countByUserIdAndActionInAndTimestampGreaterThanEqual(anyInt(), anyCollection(), any());
    }

    @Test
    void unFalloAlEvaluarNuncaInterrumpeLaDescarga() {
        when(auditoria.countByUserIdAndActionInAndTimestampGreaterThanEqual(anyInt(), anyCollection(), any()))
                .thenThrow(new IllegalStateException("base de datos caída"));

        try (MockedStatic<SecurityUtils> seguridad = mockStatic(SecurityUtils.class)) {
            seguridad.when(SecurityUtils::getCurrentUserId).thenReturn(7);
            seguridad.when(SecurityUtils::getCurrentCompanyId).thenReturn(1);

            servicio.vigilar();
        }
    }

    @Test
    void cuentaTodasLasDescargasAuditadas() {
        assertThat(DescargasMasivasService.ACCIONES_DE_DESCARGA)
                .contains("DESCARGAR_HISTORIA_CLINICA_PDF", "DESCARGAR_REPORTE_EXCEL", "EXPORTAR_AUDITORIA",
                        "DESCARGAR_ARCHIVO_CLINICO");
    }

    @Test
    void elListadoIncluyeElCorreoSoloAlLeerYCuentaLasPendientes() {
        AlertaDescargaMasiva alerta = new AlertaDescargaMasiva();
        alerta.setId(5L);
        alerta.setUserId(7);
        alerta.setDescargas(33);
        when(alertas.listar(1, true)).thenReturn(List.of(alerta));
        when(alertas.countByCompanyIdAndRevisadaAtIsNull(1)).thenReturn(1L);
        when(usuarios.correosPorId(anyCollection())).thenReturn(List.<Object[]>of(new Object[]{7, "ana@clinica.test"}));

        try (MockedStatic<SecurityUtils> seguridad = mockStatic(SecurityUtils.class)) {
            seguridad.when(SecurityUtils::getCurrentCompanyId).thenReturn(1);

            var resumen = servicio.listar(true);

            assertThat(resumen.pendientes()).isEqualTo(1);
            assertThat(resumen.alertas()).singleElement().satisfies(a -> {
                assertThat(a.usuarioCorreo()).isEqualTo("ana@clinica.test");
                assertThat(a.revisada()).isFalse();
            });
        }
    }

    @Test
    void marcarRevisadaGuardaQuienLaRevisoYLoDejaEnLaAuditoria() {
        AlertaDescargaMasiva alerta = new AlertaDescargaMasiva();
        alerta.setId(5L);
        alerta.setUserId(7);
        when(alertas.findByIdAndCompanyId(5L, 1)).thenReturn(Optional.of(alerta));

        try (MockedStatic<SecurityUtils> seguridad = mockStatic(SecurityUtils.class)) {
            seguridad.when(SecurityUtils::getCurrentCompanyId).thenReturn(1);
            seguridad.when(SecurityUtils::getCurrentUserId).thenReturn(2);

            var respuesta = servicio.marcarRevisada(5L);

            assertThat(respuesta.revisada()).isTrue();
            assertThat(alerta.getRevisadaPorId()).isEqualTo(2);
            verify(registro).log(eq(DescargasMasivasService.ACCION_REVISION), eq("Seguridad"), anyString());
        }
    }

    @Test
    void nadiePuedeRevisarLaAlertaDeOtraEmpresa() {
        when(alertas.findByIdAndCompanyId(5L, 2)).thenReturn(Optional.empty());

        try (MockedStatic<SecurityUtils> seguridad = mockStatic(SecurityUtils.class)) {
            seguridad.when(SecurityUtils::getCurrentCompanyId).thenReturn(2);

            assertThatThrownBy(() -> servicio.marcarRevisada(5L)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void sinEmpresaSeniegaElAcceso() {
        try (MockedStatic<SecurityUtils> seguridad = mockStatic(SecurityUtils.class)) {
            seguridad.when(SecurityUtils::getCurrentCompanyId).thenReturn(null);

            assertThatThrownBy(() -> servicio.listar(false)).isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void elListadoDeMascotasYLaSintesisDeIaCuentanComoDescargas() {
        assertThat(DescargasMasivasService.ACCIONES_DE_DESCARGA).contains(
                TipoDescarga.MASCOTAS_EXCEL.getAccion(), TipoDescarga.SINTESIS_CLINICA_IA_WORD.getAccion());
    }

    @Test
    void todasLasDescargasDelCatalogoCuentanParaLaAlerta() {
        for (TipoDescarga tipo : TipoDescarga.values()) {
            assertThat(DescargasMasivasService.ACCIONES_DE_DESCARGA).contains(tipo.getAccion());
        }
    }
}
