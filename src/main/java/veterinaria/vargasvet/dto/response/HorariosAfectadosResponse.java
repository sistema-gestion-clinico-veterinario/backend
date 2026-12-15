package veterinaria.vargasvet.dto.response;

import veterinaria.vargasvet.domain.enums.DiaSemana;

import java.time.LocalDate;
import java.util.List;

public record HorariosAfectadosResponse(int totalEmpleados, int totalTurnos, List<EmpleadoAfectado> empleados) {

    public static final String FUERA_DE_HORARIO = "FUERA_DE_HORARIO";
    public static final String CLINICA_CERRADA = "CLINICA_CERRADA";

    public record EmpleadoAfectado(Long empleadoId, String nombre, String cargo, List<TurnoAfectado> turnos) {
    }

    public record TurnoAfectado(DiaSemana diaSemana, String horaInicio, String horaFin, String motivo,
                                boolean semanal, int fechas, LocalDate desde, LocalDate hasta) {
    }
}
