package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import veterinaria.vargasvet.validation.StrongPassword;

@Data
public class ResetPasswordRequest {
    @NotBlank(message = "El token es obligatorio")
    @Size(max = 255, message = "El token no debe superar 255 caracteres")
    private String token;

    @NotBlank(message = "La nueva contraseña es obligatoria")
    @Size(min = 12, max = 72, message = "La nueva contraseña debe tener al menos 12 caracteres")
    @StrongPassword
    @lombok.ToString.Exclude
    private String newPassword;

    @Size(max = 20, message = "El código de verificación no es válido")
    @lombok.ToString.Exclude
    private String codigo;
}
