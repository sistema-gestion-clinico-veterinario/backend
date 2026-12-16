package veterinaria.vargasvet.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.ToString;

import java.util.List;

@Data
@AllArgsConstructor
public class ActivacionSegundoFactorResponse {
    @ToString.Exclude
    private List<String> codigosRecuperacion;
}
