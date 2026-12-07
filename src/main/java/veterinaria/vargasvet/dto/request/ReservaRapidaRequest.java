package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import veterinaria.vargasvet.validation.MeaningfulText;

import java.time.LocalDateTime;

@Data
public class ReservaRapidaRequest {

    @NotNull(message = "El ID del veterinario es obligatorio")
    private Long veterinarioId;

    @NotNull(message = "El servicio es obligatorio")
    private Long servicioId;

    @NotNull(message = "La fecha y hora de la cita son obligatorias")
    private LocalDateTime fechaHoraInicio;

    @NotBlank(message = "El motivo de la cita es obligatorio")
    @Size(min = 5, max = 250, message = "El motivo debe tener entre 5 y 250 caracteres")
    @MeaningfulText(message = "El motivo debe contener texto real, no solo numeros o simbolos")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])(?=\\S)(?!.*[{}\\[\\]<>*|\\\\^~`=@]).*\\S$", message = "El motivo contiene caracteres no permitidos")
    private String motivoCita;

    private Boolean esEmergencia = false;

    @Size(max = 80, message = "El nombre de la mascota no debe superar 80 caracteres")
    @Pattern(regexp = "^$|^[\\p{L}\\p{N} .'-]+$", message = "El nombre de la mascota contiene caracteres no permitidos")
    private String nombreMascota;

    @Size(max = 120, message = "El nombre del contacto no debe superar 120 caracteres")
    @Pattern(regexp = "^$|^[\\p{L} .'-]+$", message = "El nombre del contacto contiene caracteres no permitidos")
    private String nombreContacto;

    @Pattern(regexp = "^$|^\\+?[0-9 ]{7,15}$", message = "El teléfono debe tener entre 7 y 15 dígitos")
    private String telefono;

    @Size(max = 500, message = "Las notas no deben superar 500 caracteres")
    @MeaningfulText(message = "Las notas deben contener texto real, no solo numeros o simbolos")
    @Pattern(regexp = "^$|(?=.*[\\p{L}\\p{N}])(?=\\S)(?!.*[{}\\[\\]<>*|\\\\^~`=@]).*\\S$", message = "Las notas contienen caracteres no permitidos")
    private String notas;
}
