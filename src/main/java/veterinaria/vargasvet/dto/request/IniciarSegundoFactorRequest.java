package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class IniciarSegundoFactorRequest {
    @NotBlank(message = "El enlace es obligatorio")
    @Size(max = 200, message = "El enlace no es válido")
    @lombok.ToString.Exclude
    private String token;

    @NotBlank(message = "La contraseña es obligatoria")
    @Size(max = 72, message = "La contraseña no debe superar 72 caracteres")
    @lombok.ToString.Exclude
    private String password;
}
