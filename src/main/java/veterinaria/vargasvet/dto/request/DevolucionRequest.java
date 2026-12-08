package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;
import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.util.Map;

@Data
public class DevolucionRequest {

    private Map<MetodoPago, @Size(max = 30, message = "El número de operación no debe superar 30 caracteres") String> referencias;
}
