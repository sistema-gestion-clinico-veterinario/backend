package veterinaria.vargasvet.dto.response;

import java.util.List;

public record CajerosDePuntoResponse(List<CajeroDePuntoResponse> asignados, List<CajeroDePuntoResponse> disponibles) {
}
