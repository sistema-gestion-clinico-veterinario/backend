package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record AsignarCajerosRequest(@NotNull @Size(max = 100) List<@NotNull Integer> usuarioIds) {
}
