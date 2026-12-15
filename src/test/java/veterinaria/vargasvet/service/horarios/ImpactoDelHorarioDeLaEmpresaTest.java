package veterinaria.vargasvet.service.horarios;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.CompanyOperatingHour;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.request.CompanyOperatingHourDTO;
import veterinaria.vargasvet.dto.response.HorariosAfectadosResponse;
import veterinaria.vargasvet.dto.response.HorariosAfectadosResponse.EmpleadoAfectado;
import veterinaria.vargasvet.repository.CompanyOperatingHourRepository;
import veterinaria.vargasvet.repository.EmpleadoDelInforme;
import veterinaria.vargasvet.repository.EmpleadoRepository;
import veterinaria.vargasvet.repository.HorarioDeEmpleado;
import veterinaria.vargasvet.repository.HorarioEmpleadoRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;
import veterinaria.vargasvet.util.AppClock;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImpactoDelHorarioDeLaEmpresaTest {

    private static final Integer EMPRESA = 3;

    @Mock CompanyOperatingHourRepository horariosDeLaEmpresa;
    @Mock EmpleadoRepository empleadoRepository;
    @Mock HorarioEmpleadoRepository horarioEmpleadoRepository;

    @InjectMocks ImpactoDelHorarioDeLaEmpresa impacto;

    @BeforeEach
    void setUp() {
        UsuarioPrincipal principal = new UsuarioPrincipal(
                1, "admin@empresa.test", "", List.of(), EMPRESA,
                2, RoleScope.STAFF, RolePurpose.COMPANY_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static CompanyOperatingHour actual(DiaSemana dia, String apertura, String cierre, boolean abre) {
        CompanyOperatingHour hora = new CompanyOperatingHour();
        hora.setDiaSemana(dia);
        hora.setOpeningTime(LocalTime.parse(apertura));
        hora.setClosingTime(LocalTime.parse(cierre));
        hora.setIsOpen(abre);
        return hora;
    }

    private static CompanyOperatingHourDTO propuesto(DiaSemana dia, String apertura, String cierre, boolean abre) {
        CompanyOperatingHourDTO dto = new CompanyOperatingHourDTO();
        dto.setDiaSemana(dia);
        dto.setOpeningTime(abre ? LocalTime.parse(apertura) : null);
        dto.setClosingTime(abre ? LocalTime.parse(cierre) : null);
        dto.setIsOpen(abre);
        return dto;
    }

    private static HorarioDeEmpleado semanal(Long empleado, DiaSemana dia, String inicio, String fin) {
        return new HorarioDeEmpleado(1L, empleado, null, dia, LocalTime.parse(inicio), LocalTime.parse(fin), true);
    }

    private static HorarioDeEmpleado enFecha(Long empleado, LocalDate fecha, String inicio, String fin) {
        return new HorarioDeEmpleado(2L, empleado, fecha, null, LocalTime.parse(inicio), LocalTime.parse(fin), true);
    }

    private void empleados(EmpleadoDelInforme... lista) {
        when(empleadoRepository.findEmpleadosActivosDelInforme(EMPRESA)).thenReturn(List.of(lista));
    }

    private void turnos(HorarioDeEmpleado... lista) {
        when(horarioEmpleadoRepository.findVigentesDeLaEmpresa(EMPRESA, AppClock.today())).thenReturn(List.of(lista));
    }

    private void horarioActualTodosLosDias(String apertura, String cierre) {
        when(horariosDeLaEmpresa.findByCompanyId(EMPRESA)).thenReturn(
                java.util.Arrays.stream(DiaSemana.values()).map(d -> actual(d, apertura, cierre, true)).toList());
    }

    @Test
    void elEmpleadoConTurnoHastaLas22AparecePorqueLaEmpresaPasaACerrarALas20() {
        horarioActualTodosLosDias("08:00", "22:00");
        empleados(new EmpleadoDelInforme(10L, "Ana Pérez", "Veterinario"));
        turnos(semanal(10L, DiaSemana.LUNES, "14:00", "22:00"), semanal(10L, DiaSemana.MARTES, "08:00", "16:00"));

        HorariosAfectadosResponse resultado = impacto.calcular(EMPRESA, List.of(
                propuesto(DiaSemana.LUNES, "08:00", "20:00", true),
                propuesto(DiaSemana.MARTES, "08:00", "20:00", true)));

        assertThat(resultado.totalEmpleados()).isEqualTo(1);
        assertThat(resultado.totalTurnos()).isEqualTo(1);
        EmpleadoAfectado ana = resultado.empleados().get(0);
        assertThat(ana.nombre()).isEqualTo("Ana Pérez");
        assertThat(ana.turnos()).hasSize(1);
        assertThat(ana.turnos().get(0).diaSemana()).isEqualTo(DiaSemana.LUNES);
        assertThat(ana.turnos().get(0).horaInicio()).isEqualTo("14:00");
        assertThat(ana.turnos().get(0).horaFin()).isEqualTo("22:00");
        assertThat(ana.turnos().get(0).motivo()).isEqualTo("FUERA_DE_HORARIO");
        assertThat(ana.turnos().get(0).semanal()).isTrue();
    }

    @Test
    void unTurnoQueTerminaJustoAlCierreNoSeConsideraAfectado() {
        horarioActualTodosLosDias("08:00", "22:00");
        empleados(new EmpleadoDelInforme(10L, "Ana Pérez", "Veterinario"));
        turnos(semanal(10L, DiaSemana.LUNES, "12:00", "20:00"));

        assertThat(impacto.calcular(EMPRESA, List.of(propuesto(DiaSemana.LUNES, "08:00", "20:00", true))).empleados()).isEmpty();
    }

    @Test
    void tambienSeDetectaUnTurnoQueEmpiezaAntesDeLaNuevaApertura() {
        horarioActualTodosLosDias("08:00", "20:00");
        empleados(new EmpleadoDelInforme(10L, "Ana Pérez", "Veterinario"));
        turnos(semanal(10L, DiaSemana.LUNES, "08:00", "14:00"));

        HorariosAfectadosResponse resultado = impacto.calcular(EMPRESA, List.of(propuesto(DiaSemana.LUNES, "09:00", "20:00", true)));

        assertThat(resultado.totalEmpleados()).isEqualTo(1);
    }

    @Test
    void siLaEmpresaDejaDeAbrirUnDiaTodosLosTurnosDeEseDiaQuedanAfectados() {
        horarioActualTodosLosDias("08:00", "20:00");
        empleados(new EmpleadoDelInforme(10L, "Ana Pérez", "Veterinario"), new EmpleadoDelInforme(11L, "Luis Soto", "Recepción"));
        turnos(semanal(10L, DiaSemana.DOMINGO, "09:00", "13:00"), semanal(11L, DiaSemana.DOMINGO, "10:00", "14:00"),
                semanal(11L, DiaSemana.LUNES, "10:00", "14:00"));

        HorariosAfectadosResponse resultado = impacto.calcular(EMPRESA, List.of(propuesto(DiaSemana.DOMINGO, null, null, false)));

        assertThat(resultado.totalEmpleados()).isEqualTo(2);
        assertThat(resultado.empleados()).allSatisfy(e -> assertThat(e.turnos()).hasSize(1));
        assertThat(resultado.empleados().get(0).turnos().get(0).motivo()).isEqualTo("CLINICA_CERRADA");
    }

    @Test
    void losTurnosPorFechaSeAgrupanConSuRangoYCantidad() {
        horarioActualTodosLosDias("08:00", "22:00");
        empleados(new EmpleadoDelInforme(10L, "Ana Pérez", "Veterinario"));
        LocalDate lunes1 = AppClock.today().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY));
        turnos(enFecha(10L, lunes1, "14:00", "22:00"), enFecha(10L, lunes1.plusWeeks(1), "14:00", "22:00"),
                enFecha(10L, lunes1.plusWeeks(2), "14:00", "22:00"), enFecha(10L, lunes1.plusDays(1), "14:00", "18:00"));

        HorariosAfectadosResponse resultado = impacto.calcular(EMPRESA, List.of(propuesto(DiaSemana.LUNES, "08:00", "20:00", true)));

        assertThat(resultado.totalTurnos()).isEqualTo(3);
        var turno = resultado.empleados().get(0).turnos().get(0);
        assertThat(turno.semanal()).isFalse();
        assertThat(turno.fechas()).isEqualTo(3);
        assertThat(turno.desde()).isEqualTo(lunes1);
        assertThat(turno.hasta()).isEqualTo(lunes1.plusWeeks(2));
    }

    @Test
    void unEmpleadoQueYaNoEstaActivoNoAparece() {
        horarioActualTodosLosDias("08:00", "22:00");
        empleados(new EmpleadoDelInforme(10L, "Ana Pérez", "Veterinario"));
        turnos(semanal(10L, DiaSemana.LUNES, "14:00", "20:00"), semanal(99L, DiaSemana.LUNES, "14:00", "22:00"));

        HorariosAfectadosResponse resultado = impacto.calcular(EMPRESA, List.of(propuesto(DiaSemana.LUNES, "08:00", "20:00", true)));

        assertThat(resultado.empleados()).isEmpty();
    }

    @Test
    void losDiasQueNoSeEnvianConservanElHorarioActual() {
        horarioActualTodosLosDias("08:00", "18:00");
        empleados(new EmpleadoDelInforme(10L, "Ana Pérez", "Veterinario"));
        turnos(semanal(10L, DiaSemana.MARTES, "10:00", "19:00"));

        HorariosAfectadosResponse resultado = impacto.calcular(EMPRESA, List.of(propuesto(DiaSemana.LUNES, "08:00", "20:00", true)));

        assertThat(resultado.totalEmpleados()).isEqualTo(1);
        assertThat(resultado.empleados().get(0).turnos().get(0).diaSemana()).isEqualTo(DiaSemana.MARTES);
    }

    @Test
    void siLaEmpresaNoTieneHorarioDefinidoParaElDiaNoHayRestriccion() {
        when(horariosDeLaEmpresa.findByCompanyId(EMPRESA)).thenReturn(List.of());
        empleados(new EmpleadoDelInforme(10L, "Ana Pérez", "Veterinario"));

        assertThat(impacto.calcular(EMPRESA, null).empleados()).isEmpty();
    }

    @Test
    void sinEmpleadosActivosNoConsultaTurnos() {
        horarioActualTodosLosDias("08:00", "22:00");
        empleados();

        assertThat(impacto.calcular(EMPRESA, List.of(propuesto(DiaSemana.LUNES, "08:00", "20:00", true))).totalEmpleados()).isZero();
    }

    @Test
    void elAdministradorNoPuedeConsultarOtraEmpresa() {
        assertThatThrownBy(() -> impacto.calcular(99, List.of()))
                .isInstanceOf(AccessDeniedException.class);
    }
}
