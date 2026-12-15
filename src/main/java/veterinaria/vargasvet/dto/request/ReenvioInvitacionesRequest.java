package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ReenvioInvitacionesRequest(
        @NotEmpty(message = "Selecciona al menos un cliente")
        @Size(max = 50, message = "Puedes reenviar hasta 50 invitaciones por vez")
        List<Long> ids) {
}
