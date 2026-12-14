package veterinaria.vargasvet.ers.personal;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import veterinaria.vargasvet.domain.entity.Empleado;
import veterinaria.vargasvet.domain.entity.HorarioEmpleado;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.domain.enums.Genero;
import veterinaria.vargasvet.domain.enums.TipoDocumentoIdentidad;
import veterinaria.vargasvet.repository.EmpleadoRepository;
import veterinaria.vargasvet.repository.HorarioEmpleadoRepository;
import veterinaria.vargasvet.util.AppClock;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class HorarioVigenteRepositoryIntegrationTest {

    private static final LocalDate HOY = LocalDate.of(2026, 12, 14);

    @Autowired private EmpleadoRepository empleadoRepository;
    @Autowired private HorarioEmpleadoRepository horarioRepository;

    private Empleado empleado(String documento) {
        Empleado empleado = new Empleado();
        empleado.setTipoDocumentoIdentidad(TipoDocumentoIdentidad.DNI);
        empleado.setNumeroDocumentoIdentidad(documento);
        empleado.setGenero(Genero.FEMENINO);
        empleado.setEstado(true);
        return empleadoRepository.saveAndFlush(empleado);
    }

    private void horario(Empleado empleado, LocalDate fecha, DiaSemana dia, boolean activo) {
        HorarioEmpleado fila = new HorarioEmpleado();
        fila.setEmpleado(empleado);
        fila.setFecha(fecha);
        fila.setDiaSemana(dia);
        fila.setHoraInicio(LocalTime.of(8, 0));
        fila.setHoraFin(LocalTime.of(13, 0));
        fila.setActivo(activo);
        fila.setCreatedAt(AppClock.now());
        horarioRepository.saveAndFlush(fila);
    }

    @Test
    void elHorarioVigenteIncluyeLaPlantillaYLosTurnosDesdeHoyPeroNoLosPasadosNiLosInactivos() {
        Empleado ana = empleado("99999011");
        horario(ana, null, DiaSemana.LUNES, true);
        horario(ana, HOY, DiaSemana.LUNES, true);
        horario(ana, HOY.plusDays(3), DiaSemana.JUEVES, true);
        horario(ana, HOY.minusDays(2), DiaSemana.SABADO, true);
        horario(ana, null, DiaSemana.MARTES, false);

        var vigentes = horarioRepository.findVigentesDelEmpleado(ana.getId(), HOY);

        assertThat(vigentes).hasSize(3);
        assertThat(vigentes).noneMatch(h -> h.fecha() != null && h.fecha().isBefore(HOY));
        assertThat(vigentes).noneMatch(h -> Boolean.FALSE.equals(h.activo()));
    }

    @Test
    void elHorarioVigenteDeLaEmpresaSoloTraeLoDeSuEmpresa() {
        Empleado ana = empleado("99999012");
        horario(ana, null, DiaSemana.LUNES, true);

        assertThat(horarioRepository.findVigentesDeLaEmpresa(123456, HOY)).isEmpty();
        assertThat(horarioRepository.findVigentesDelEmpleado(ana.getId(), HOY)).hasSize(1);
    }
}
