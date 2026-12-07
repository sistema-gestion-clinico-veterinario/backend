package veterinaria.vargasvet.dto.response;

import java.time.LocalDateTime;
import java.util.List;

public record ProcedenciaDatoResponse(Long id, String evento, String fuente, String fuenteDescripcion,
                                      String actor, List<String> datos, String finalidad,
                                      boolean avisoInformado, Integer avisoVersion, LocalDateTime registradoEn) {
}
