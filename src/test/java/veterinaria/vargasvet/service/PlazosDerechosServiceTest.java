package veterinaria.vargasvet.service;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.access.AccessDeniedException;
import veterinaria.vargasvet.domain.entity.SolicitudCancelacionDatos;
import veterinaria.vargasvet.domain.entity.SolicitudDerechoDatos;
import veterinaria.vargasvet.domain.enums.EstadoSolicitudCancelacion;
import veterinaria.vargasvet.domain.enums.EstadoSolicitudDerecho;
import veterinaria.vargasvet.dto.response.ResumenPlazosDerechosResponse;
import veterinaria.vargasvet.repository.SolicitudCancelacionDatosRepository;
import veterinaria.vargasvet.repository.SolicitudDerechoDatosRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.util.AppClock;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class PlazosDerechosServiceTest {

    private final SolicitudDerechoDatosRepository derechos = mock(SolicitudDerechoDatosRepository.class);
    private final SolicitudCancelacionDatosRepository cancelaciones = mock(SolicitudCancelacionDatosRepository.class);
    private final PlazosDerechosService service = new PlazosDerechosService(derechos, cancelaciones);
    private final LocalDate hoy = AppClock.today();

    private SolicitudDerechoDatos derecho(EstadoSolicitudDerecho estado, LocalDate limite, LocalDateTime resuelta) {
        SolicitudDerechoDatos s = new SolicitudDerechoDatos();
        s.setEstado(estado);
        s.setFechaLimite(limite);
        s.setResueltaAt(resuelta);
        return s;
    }

    private SolicitudCancelacionDatos cancelacion(EstadoSolicitudCancelacion estado, LocalDate limite, LocalDateTime resuelta) {
        SolicitudCancelacionDatos s = new SolicitudCancelacionDatos();
        s.setEstado(estado);
        s.setFechaLimite(limite);
        s.setResueltaAt(resuelta);
        return s;
    }

    private ResumenPlazosDerechosResponse resumir(List<SolicitudDerechoDatos> d, List<SolicitudCancelacionDatos> c) {
        when(derechos.listar(eq(7), any())).thenReturn(d);
        when(cancelaciones.listar(eq(7), any())).thenReturn(c);
        try (MockedStatic<SecurityUtils> seguridad = mockStatic(SecurityUtils.class)) {
            seguridad.when(SecurityUtils::getCurrentCompanyId).thenReturn(7);
            return service.resumen();
        }
    }

    @Test
    void separaLasAbiertasEnATiempoProximasYVencidas() {
        var resumen = resumir(List.of(
                derecho(EstadoSolicitudDerecho.RECIBIDA, hoy.plusDays(60), null),
                derecho(EstadoSolicitudDerecho.EN_REVISION, hoy, null),
                derecho(EstadoSolicitudDerecho.REQUIERE_INFORMACION, hoy.minusDays(1), null)),
                List.of(cancelacion(EstadoSolicitudCancelacion.PENDIENTE, hoy.minusDays(2), null)));

        assertThat(resumen.acceso().abiertas()).isEqualTo(3);
        assertThat(resumen.acceso().proximasAVencer()).isEqualTo(1);
        assertThat(resumen.acceso().vencidas()).isEqualTo(1);
        assertThat(resumen.cancelacion().vencidas()).isEqualTo(1);
        assertThat(resumen.total().abiertas()).isEqualTo(4);
        assertThat(resumen.total().vencidas()).isEqualTo(2);
        assertThat(resumen.total().porcentajeEnPlazo()).isNull();
        assertThat(resumen.total().cumpleMeta()).isNull();
    }

    @Test
    void cumpleLaMetaConVeinteResueltasYUnaFueraDePlazo() {
        List<SolicitudDerechoDatos> lista = new ArrayList<>();
        for (int i = 0; i < 19; i++) {
            lista.add(derecho(EstadoSolicitudDerecho.ATENDIDA, hoy.minusDays(5), hoy.minusDays(8).atTime(10, 0)));
        }
        lista.add(derecho(EstadoSolicitudDerecho.ATENDIDA, hoy.minusDays(10), hoy.minusDays(2).atTime(10, 0)));

        var resumen = resumir(lista, List.of());

        assertThat(resumen.total().resueltas()).isEqualTo(20);
        assertThat(resumen.total().resueltasEnPlazo()).isEqualTo(19);
        assertThat(resumen.total().porcentajeEnPlazo()).isEqualTo(95);
        assertThat(resumen.total().cumpleMeta()).isTrue();
        assertThat(resumen.metaPorcentaje()).isEqualTo(95);
    }

    @Test
    void noCumpleLaMetaConDosFueraDePlazoDeVeinte() {
        List<SolicitudDerechoDatos> lista = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            lista.add(derecho(EstadoSolicitudDerecho.RECHAZADA, hoy.minusDays(5), hoy.minusDays(8).atTime(10, 0)));
        }
        for (int i = 0; i < 2; i++) {
            lista.add(derecho(EstadoSolicitudDerecho.ATENDIDA, hoy.minusDays(10), hoy.minusDays(2).atTime(10, 0)));
        }

        var resumen = resumir(lista, List.of());

        assertThat(resumen.total().porcentajeEnPlazo()).isEqualTo(90);
        assertThat(resumen.total().cumpleMeta()).isFalse();
    }

    @Test
    void cuentaLasEjecutadasYRechazadasDeCancelacionYIgnoraLasMuyAntiguas() {
        var resumen = resumir(
                List.of(derecho(EstadoSolicitudDerecho.ATENDIDA, hoy.minusMonths(20), hoy.minusMonths(20).atTime(9, 0))),
                List.of(cancelacion(EstadoSolicitudCancelacion.EJECUTADA, hoy.minusDays(3), hoy.minusDays(5).atTime(9, 0)),
                        cancelacion(EstadoSolicitudCancelacion.RECHAZADA, hoy.minusDays(3), hoy.minusDays(1).atTime(9, 0))));

        assertThat(resumen.acceso().resueltas()).isZero();
        assertThat(resumen.cancelacion().resueltas()).isEqualTo(2);
        assertThat(resumen.cancelacion().resueltasEnPlazo()).isEqualTo(1);
        assertThat(resumen.cancelacion().porcentajeEnPlazo()).isEqualTo(50);
    }

    @Test
    void exigeUnaEmpresaSeleccionada() {
        try (MockedStatic<SecurityUtils> seguridad = mockStatic(SecurityUtils.class)) {
            seguridad.when(SecurityUtils::getCurrentCompanyId).thenReturn(null);

            assertThatThrownBy(service::resumen).isInstanceOf(AccessDeniedException.class);
        }
    }
}
