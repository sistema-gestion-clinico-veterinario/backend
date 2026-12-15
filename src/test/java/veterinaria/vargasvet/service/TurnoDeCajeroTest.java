package veterinaria.vargasvet.service;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.repository.HorarioDeEmpleado;
import veterinaria.vargasvet.repository.HorarioEmpleadoRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TurnoDeCajeroTest {

    private static final LocalDate LUNES = LocalDate.of(2026, 12, 14);

    private final HorarioEmpleadoRepository repositorio = Mockito.mock(HorarioEmpleadoRepository.class);
    private final TurnoDeCajero turno = new TurnoDeCajero(repositorio);

    private static HorarioDeEmpleado plantilla(DiaSemana dia, int desde, int hasta) {
        return new HorarioDeEmpleado(1L, 5L, null, dia, LocalTime.of(desde, 0), LocalTime.of(hasta, 0), true);
    }

    private static HorarioDeEmpleado fecha(LocalDate dia, int desde, int hasta) {
        return new HorarioDeEmpleado(2L, 5L, dia, DiaSemana.desde(dia.getDayOfWeek()),
                LocalTime.of(desde, 0), LocalTime.of(hasta, 0), true);
    }

    private TurnoDeCajero.Estado estado(LocalDateTime ahora, HorarioDeEmpleado... filas) {
        return turno.estado(List.of(filas), ahora);
    }

    @Test
    void usaLaPlantillaSemanalDelDiaDeLaSemana() {
        var lunes = estado(LUNES.atTime(9, 0), plantilla(DiaSemana.LUNES, 8, 13), plantilla(DiaSemana.MARTES, 14, 18));
        var martes = estado(LUNES.plusDays(1).atTime(9, 0), plantilla(DiaSemana.LUNES, 8, 13), plantilla(DiaSemana.MARTES, 14, 18));

        assertThat(lunes.dentro()).isTrue();
        assertThat(martes.dentro()).isFalse();
        assertThat(martes.tramosDeHoy()).isEqualTo("14:00–18:00");
    }

    @Test
    void elTurnoIncluyeElInicioYExcluyeElFin() {
        var filas = new HorarioDeEmpleado[]{plantilla(DiaSemana.LUNES, 8, 13)};

        assertThat(estado(LUNES.atTime(8, 0), filas).dentro()).isTrue();
        assertThat(estado(LUNES.atTime(12, 59), filas).dentro()).isTrue();
        assertThat(estado(LUNES.atTime(13, 0), filas).dentro()).isFalse();
        assertThat(estado(LUNES.atTime(7, 59), filas).dentro()).isFalse();
    }

    @Test
    void unTurnoDeFechaConcretaReemplazaLaPlantillaDeEseDia() {
        var estado = estado(LUNES.atTime(9, 0), plantilla(DiaSemana.LUNES, 8, 13), fecha(LUNES, 15, 20));

        assertThat(estado.dentro()).isFalse();
        assertThat(estado.tramosDeHoy()).isEqualTo("15:00–20:00");
        assertThat(estado(LUNES.atTime(16, 0), plantilla(DiaSemana.LUNES, 8, 13), fecha(LUNES, 15, 20)).dentro()).isTrue();
    }

    @Test
    void conVariosTramosEnElDiaBastaEstarEnUno() {
        var filas = new HorarioDeEmpleado[]{plantilla(DiaSemana.LUNES, 8, 12), plantilla(DiaSemana.LUNES, 14, 18)};

        assertThat(estado(LUNES.atTime(13, 0), filas).dentro()).isFalse();
        assertThat(estado(LUNES.atTime(15, 0), filas).dentro()).isTrue();
        assertThat(estado(LUNES.atTime(13, 0), filas).tramosDeHoy()).isEqualTo("08:00–12:00 y 14:00–18:00");
    }

    @Test
    void sinHorarioNuncaEstaDentroYLoIndica() {
        var estado = turno.estado(List.of(), LUNES.atTime(9, 0));

        assertThat(estado.tieneHorario()).isFalse();
        assertThat(estado.dentro()).isFalse();
        assertThat(estado.resumen()).isNull();
        assertThat(estado.tramosDeHoy()).isEqualTo("sin turno hoy");
    }

    @Test
    void elResumenAgrupaLosDiasConsecutivosConElMismoTramo() {
        var filas = List.of(
                plantilla(DiaSemana.LUNES, 8, 13), plantilla(DiaSemana.MARTES, 8, 13), plantilla(DiaSemana.MIERCOLES, 8, 13),
                plantilla(DiaSemana.VIERNES, 8, 13), plantilla(DiaSemana.SABADO, 14, 18));

        assertThat(turno.resumen(filas)).isEqualTo("Lun–Mié, Vie 08:00–13:00 · Sáb 14:00–18:00");
    }

    @Test
    void dosDiasSeguidosSeEscribenSeparadosYSoloFechasMuestraElProximoTurno() {
        assertThat(turno.resumen(List.of(plantilla(DiaSemana.LUNES, 9, 17), plantilla(DiaSemana.MARTES, 9, 17))))
                .isEqualTo("Lun, Mar 09:00–17:00");
        assertThat(turno.resumen(List.of(fecha(LUNES, 9, 17), fecha(LUNES.plusDays(1), 10, 12)))).isEqualTo("Próx. 14/12 09:00–17:00");
    }

    @Test
    void consultaElHorarioVigenteDelEmpleadoDesdeHoy() {
        Mockito.when(repositorio.findVigentesDelEmpleado(5L, LUNES))
                .thenReturn(List.of(plantilla(DiaSemana.LUNES, 8, 13)));

        assertThat(turno.de(5L, LUNES.atTime(9, 0)).dentro()).isTrue();
    }

    @Test
    void agrupaElHorarioDeLaEmpresaPorEmpleado() {
        Mockito.when(repositorio.findVigentesDeLaEmpresa(7, LUNES)).thenReturn(List.of(
                new HorarioDeEmpleado(1L, 5L, null, DiaSemana.LUNES, LocalTime.of(8, 0), LocalTime.of(9, 0), true),
                new HorarioDeEmpleado(2L, 6L, null, DiaSemana.LUNES, LocalTime.of(8, 0), LocalTime.of(9, 0), true),
                new HorarioDeEmpleado(3L, 5L, null, DiaSemana.MARTES, LocalTime.of(8, 0), LocalTime.of(9, 0), true)));

        var porEmpleado = turno.vigentesDeLaEmpresa(7, LUNES);

        assertThat(porEmpleado.get(5L)).hasSize(2);
        assertThat(porEmpleado.get(6L)).hasSize(1);
    }
}
