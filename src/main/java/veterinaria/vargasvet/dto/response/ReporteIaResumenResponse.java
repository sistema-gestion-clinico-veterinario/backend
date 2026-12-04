package veterinaria.vargasvet.dto.response;

import java.time.LocalDateTime;

public record ReporteIaResumenResponse(
        Long id, Long mascotaId, String escenario, String creadoPorNombre,
        String creadoPorEmail, String rol, LocalDateTime creadoEn
) {}
