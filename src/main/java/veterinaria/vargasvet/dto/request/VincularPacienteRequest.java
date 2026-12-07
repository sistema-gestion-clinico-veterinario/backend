package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class VincularPacienteRequest {

    @NotNull(message = "Selecciona la mascota registrada")
    private Long mascotaId;
}
