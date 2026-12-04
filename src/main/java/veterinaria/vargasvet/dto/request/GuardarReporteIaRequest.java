package veterinaria.vargasvet.dto.request;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record GuardarReporteIaRequest(
        @Size(max = 80) String escenario,
        @NotNull JsonNode contenido
) {}
