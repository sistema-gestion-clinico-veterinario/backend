package veterinaria.vargasvet.dto.response;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ConsultaCierreRevisionResponse {
    private boolean completa;
    private List<String> pendientes;
}
