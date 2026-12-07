package veterinaria.vargasvet.dto.response;

import java.time.LocalDateTime;

public record AlertaDescargaMasivaResponse(
        Long id,
        Integer usuarioId,
        String usuarioCorreo,
        int descargas,
        int umbral,
        int ventanaMinutos,
        LocalDateTime detectadaAt,
        LocalDateTime actualizadaAt,
        boolean revisada,
        LocalDateTime revisadaAt) {
}
