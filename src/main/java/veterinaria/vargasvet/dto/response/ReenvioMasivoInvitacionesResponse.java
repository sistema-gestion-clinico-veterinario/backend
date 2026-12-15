package veterinaria.vargasvet.dto.response;

import java.util.List;

public record ReenvioMasivoInvitacionesResponse(Long loteId, String estado, int total, int procesadas,
                                                int enviadas, int omitidas, int fallidas, List<Resultado> resultados) {

    public static final String ENVIADA = "ENVIADA";
    public static final String OMITIDA = "OMITIDA";
    public static final String FALLIDA = "FALLIDA";

    public record Resultado(Long id, String estado, String motivo) {
    }
}
