package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import veterinaria.vargasvet.domain.enums.MenuPresentation;

public record VentanaRequest(
        @NotBlank(message = "El codigo de la ventana es obligatorio")
        @Size(min = 3, max = 80, message = "El codigo debe tener entre 3 y 80 caracteres")
        @Pattern(regexp = "^[A-Za-z0-9_\\s-]+$", message = "El codigo solo puede contener letras, numeros, guiones y espacios")
        String codigo,

        @NotBlank(message = "El nombre de la ventana es obligatorio")
        @Size(min = 2, max = 80, message = "El nombre debe tener entre 2 y 80 caracteres")
        String nombre,

        @Size(max = 40, message = "El grupo no debe superar 40 caracteres")
        @Pattern(regexp = "^$|^[A-Za-z0-9_\\s-]+$", message = "El grupo solo puede contener letras, numeros, guiones y espacios")
        String grupo,

        @Min(value = 0, message = "El orden no puede ser negativo")
        Integer orden,

        Boolean activo,

        @Size(max = 60, message = "El icono no debe superar 60 caracteres")
        String icono,

        MenuPresentation presentacionDefault) {

    public int ordenOCero() {
        return orden == null ? 0 : orden;
    }

    public boolean activoPorDefecto() {
        return activo == null || activo;
    }

    public MenuPresentation presentacionOAgrupada() {
        return presentacionDefault == null ? MenuPresentation.GROUPED : presentacionDefault;
    }
}
