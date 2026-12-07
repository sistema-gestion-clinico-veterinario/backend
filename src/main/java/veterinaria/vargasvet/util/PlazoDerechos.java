package veterinaria.vargasvet.util;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;

public final class PlazoDerechos {

    public static final int DIAS_HABILES_PARA_ALERTAR = 3;
    public static final int META_PORCENTAJE_EN_PLAZO = 95;
    public static final int MESES_DE_MEDICION = 12;

    private PlazoDerechos() {
    }

    public static int diasHabilesRestantes(LocalDate hoy, LocalDate fechaLimite) {
        int dias = 0;
        for (LocalDate dia = hoy.plusDays(1); !dia.isAfter(fechaLimite); dia = dia.plusDays(1)) {
            if (esHabil(dia)) {
                dias++;
            }
        }
        return dias;
    }

    public static boolean proximaAVencer(LocalDate hoy, LocalDate fechaLimite) {
        return !fechaLimite.isBefore(hoy) && diasHabilesRestantes(hoy, fechaLimite) <= DIAS_HABILES_PARA_ALERTAR;
    }

    public static boolean resueltaEnPlazo(LocalDateTime resueltaAt, LocalDate fechaLimite) {
        return resueltaAt != null && !resueltaAt.toLocalDate().isAfter(fechaLimite);
    }

    private static boolean esHabil(LocalDate dia) {
        return dia.getDayOfWeek() != DayOfWeek.SATURDAY && dia.getDayOfWeek() != DayOfWeek.SUNDAY;
    }
}
