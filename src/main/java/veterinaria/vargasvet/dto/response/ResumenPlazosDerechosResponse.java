package veterinaria.vargasvet.dto.response;

import java.time.LocalDate;

public record ResumenPlazosDerechosResponse(
        Plazos acceso,
        Plazos cancelacion,
        Plazos total,
        int metaPorcentaje,
        int diasHabilesParaAlertar,
        LocalDate medidoDesde) {

    public record Plazos(
            int abiertas,
            int proximasAVencer,
            int vencidas,
            int resueltas,
            int resueltasEnPlazo,
            Integer porcentajeEnPlazo,
            Boolean cumpleMeta) {
    }
}
