package veterinaria.vargasvet.util;

import java.time.LocalDate;

public final class MayoriaDeEdad {

    public static final int EDAD_MINIMA = 18;
    public static final int EDAD_MAXIMA = 120;
    public static final String MENSAJE_MENOR = "El propietario debe ser mayor de edad (18 años cumplidos)";
    public static final String MENSAJE_FECHA_INVALIDA = "La fecha de nacimiento no es válida";
    public static final String MENSAJE_OBLIGATORIA = "La fecha de nacimiento del propietario es obligatoria";

    private MayoriaDeEdad() {
    }

    public static boolean esPlausible(LocalDate nacimiento, LocalDate hoy) {
        return nacimiento == null
                || (!nacimiento.isAfter(hoy) && !nacimiento.isBefore(hoy.minusYears(EDAD_MAXIMA)));
    }

    public static boolean esMayor(LocalDate nacimiento, LocalDate hoy) {
        return nacimiento == null || !nacimiento.isAfter(hoy.minusYears(EDAD_MINIMA));
    }

    public static void exigirVigente(LocalDate nacimiento) {
        if (nacimiento == null) {
            throw new IllegalArgumentException(MENSAJE_OBLIGATORIA);
        }
        validar(nacimiento);
    }

    public static void validar(LocalDate nacimiento) {
        LocalDate hoy = AppClock.today();
        if (!esPlausible(nacimiento, hoy)) {
            throw new IllegalArgumentException(MENSAJE_FECHA_INVALIDA);
        }
        if (!esMayor(nacimiento, hoy)) {
            throw new IllegalArgumentException(MENSAJE_MENOR);
        }
    }
}
