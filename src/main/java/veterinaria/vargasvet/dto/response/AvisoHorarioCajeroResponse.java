package veterinaria.vargasvet.dto.response;

import java.util.List;

public record AvisoHorarioCajeroResponse(String nombre, List<String> puntos, String horario, boolean sinHorario) {
}
