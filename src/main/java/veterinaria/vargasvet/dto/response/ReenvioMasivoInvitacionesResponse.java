package veterinaria.vargasvet.dto.response;

public record ReenvioMasivoInvitacionesResponse(int enviadas, int omitidas, int fallidas, boolean hayMas) {
}
