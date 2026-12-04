package veterinaria.vargasvet.dto.response;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;

public record ReporteIaDetalleResponse(
        Long id, Long mascotaId, String escenario, String creadoPorNombre,
        String creadoPorEmail, String rol, LocalDateTime creadoEn, JsonNode contenido
) {}
