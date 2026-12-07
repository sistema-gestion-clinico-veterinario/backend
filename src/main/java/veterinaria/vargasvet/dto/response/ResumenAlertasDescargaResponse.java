package veterinaria.vargasvet.dto.response;

import java.util.List;

public record ResumenAlertasDescargaResponse(
        long pendientes,
        int umbral,
        int ventanaMinutos,
        List<AlertaDescargaMasivaResponse> alertas) {
}
