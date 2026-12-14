package veterinaria.vargasvet.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.Caja;
import veterinaria.vargasvet.domain.entity.CajaCajero;
import veterinaria.vargasvet.domain.entity.Empleado;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.repository.CajaCajeroRepository;
import veterinaria.vargasvet.repository.EmpleadoRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ControlDeTurnoDeCajaTest {

    private static final int SEDE = 7;

    @Mock CajaCajeroRepository cajaCajeroRepository;
    @Mock EmpleadoRepository empleadoRepository;
    @Mock TurnoDeCajero turnoDeCajero;
    @Mock AuditLogService auditLogService;

    private ControlDeTurnoDeCaja control;

    @BeforeEach
    void setUp() {
        control = new ControlDeTurnoDeCaja(cajaCajeroRepository, empleadoRepository, turnoDeCajero, auditLogService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void sesion(RolePurpose purpose, int usuarioId) {
        UsuarioPrincipal principal = new UsuarioPrincipal(usuarioId, "u" + usuarioId + "@example.test", "", List.of(),
                SEDE, 2, RoleScope.STAFF, purpose, 0L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private Caja caja() {
        Caja caja = new Caja();
        caja.setId(1L);
        caja.setNombre("Caja 1");
        return caja;
    }

    private CajaCajero asignacion(int usuarioId) {
        CajaCajero fila = new CajaCajero();
        fila.setCajaId(1L);
        fila.setUsuarioId(usuarioId);
        return fila;
    }

    private void turno(int usuarioId, boolean tieneHorario, boolean dentro) {
        Empleado empleado = new Empleado();
        empleado.setId(100L + usuarioId);
        when(empleadoRepository.findByUserIdAndCompanyIdAndEstadoTrue(usuarioId, SEDE)).thenReturn(Optional.of(empleado));
        when(turnoDeCajero.de(eq(100L + usuarioId), any())).thenReturn(new TurnoDeCajero.Estado(
                tieneHorario, dentro, tieneHorario ? List.of(new TurnoDeCajero.Tramo(
                        java.time.LocalTime.of(8, 0), java.time.LocalTime.of(13, 0))) : List.of(), null));
    }

    @Test
    void sinCajerosAsignadosNoHayRestriccion() {
        sesion(RolePurpose.CUSTOM, 21);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of());

        control.validarApertura(caja(), SEDE);

        verify(auditLogService, never()).log(any(Integer.class), anyString(), anyString(), anyString());
    }

    @Test
    void elCajeroAsignadoDentroDeSuHorarioPuedeAbrir() {
        sesion(RolePurpose.CUSTOM, 21);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(21)));
        turno(21, true, true);

        control.validarApertura(caja(), SEDE);

        verify(auditLogService, never()).log(any(Integer.class), anyString(), anyString(), anyString());
    }

    @Test
    void elCajeroAsignadoFueraDeSuHorarioNoPuedeAbrir() {
        sesion(RolePurpose.CUSTOM, 21);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(21)));
        turno(21, true, false);

        assertThatThrownBy(() -> control.validarApertura(caja(), SEDE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fuera de tu horario")
                .hasMessageContaining("08:00–13:00")
                .hasMessageContaining("administrador");
    }

    @Test
    void elCajeroSinHorarioCargadoNoPuedeAbrir() {
        sesion(RolePurpose.CUSTOM, 21);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(21)));
        turno(21, false, false);

        assertThatThrownBy(() -> control.validarApertura(caja(), SEDE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fuera de tu horario")
                .hasMessageContaining("sin turno hoy");
    }

    @Test
    void quienNoEstaAsignadoNoPuedeAbrirUnPuntoConCajeros() {
        sesion(RolePurpose.CUSTOM, 99);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(21)));

        assertThatThrownBy(() -> control.validarApertura(caja(), SEDE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No eres cajero de «Caja 1»");
        verify(turnoDeCajero, never()).de(any(), any());
    }

    @Test
    void elAdministradorFueraDeTurnoPuedeAbrirYQuedaAuditado() {
        sesion(RolePurpose.COMPANY_ADMIN, 10);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(21)));

        control.validarApertura(caja(), SEDE);

        verify(auditLogService).log(eq(SEDE), eq("ABRIR_CAJA_FUERA_DE_TURNO"), eq("Caja"),
                contains("no está asignado como cajero"));
    }

    @Test
    void elAdministradorAsignadoFueraDeSuHorarioTambienQuedaAuditado() {
        sesion(RolePurpose.COMPANY_ADMIN, 10);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(10)));
        turno(10, true, false);

        control.validarApertura(caja(), SEDE);

        verify(auditLogService).log(eq(SEDE), eq("ABRIR_CAJA_FUERA_DE_TURNO"), eq("Caja"),
                contains("su horario de hoy es 08:00–13:00"));
    }

    @Test
    void elAdministradorDentroDeTurnoNoGeneraAuditoriaExtra() {
        sesion(RolePurpose.COMPANY_ADMIN, 10);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(10)));
        turno(10, true, true);

        control.validarApertura(caja(), SEDE);

        verify(auditLogService, never()).log(any(Integer.class), anyString(), anyString(), anyString());
    }

    @Test
    void sinEmpleadoActivoElAsignadoCuentaComoSinHorario() {
        sesion(RolePurpose.CUSTOM, 21);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(21)));
        when(empleadoRepository.findByUserIdAndCompanyIdAndEstadoTrue(21, SEDE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> control.validarApertura(caja(), SEDE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fuera de tu horario");
    }
}
