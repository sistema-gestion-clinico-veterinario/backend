package veterinaria.vargasvet.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.ToString;

@Data
@AllArgsConstructor
public class InicioSegundoFactorResponse {
    @ToString.Exclude
    private String secreto;
    @ToString.Exclude
    private String uri;
}
