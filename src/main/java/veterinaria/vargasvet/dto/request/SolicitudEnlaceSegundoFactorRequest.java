package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class SolicitudEnlaceSegundoFactorRequest {
    @NotBlank(message = "El usuario es obligatorio")
    @Size(max = 50, message = "El usuario no debe superar 50 caracteres")
    private String username;
}
