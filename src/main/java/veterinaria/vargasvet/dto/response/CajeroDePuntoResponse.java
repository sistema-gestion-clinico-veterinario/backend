package veterinaria.vargasvet.dto.response;

public record CajeroDePuntoResponse(Integer usuarioId, String nombre, String email, String horario, boolean sinHorario) {

    public CajeroDePuntoResponse(Integer usuarioId, String nombre, String email) {
        this(usuarioId, nombre, email, null, false);
    }
}
