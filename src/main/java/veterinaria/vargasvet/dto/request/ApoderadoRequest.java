package veterinaria.vargasvet.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import veterinaria.vargasvet.domain.enums.Genero;
import veterinaria.vargasvet.domain.enums.TipoDocumentoIdentidad;
import veterinaria.vargasvet.dto.ProtectedPersonalData;
import veterinaria.vargasvet.util.AppClock;
import veterinaria.vargasvet.util.DataMasking;
import veterinaria.vargasvet.util.MayoriaDeEdad;
import veterinaria.vargasvet.validation.MeaningfulText;

import java.time.LocalDate;
import java.util.Set;

@Data
public class ApoderadoRequest implements ProtectedPersonalData {
    private Long id;
    @NotBlank
    @Size(min = 2, max = 80, message = "El nombre debe tener entre 2 y 80 caracteres")
    @Pattern(regexp = "^[\\p{L}\\s]+$", message = "El nombre solo debe contener letras y espacios")
    private String nombre;
    @NotBlank
    @Size(min = 2, max = 80, message = "El apellido debe tener entre 2 y 80 caracteres")
    @Pattern(regexp = "^[\\p{L}\\s]+$", message = "El apellido solo debe contener letras y espacios")
    private String apellido;
    @NotNull
    private TipoDocumentoIdentidad tipoDocumento;
    @NotBlank
    @Size(max = 20, message = "El documento no debe superar 20 caracteres")
    private String numeroDocumento;
    @NotBlank
    @Email(message = "Formato de correo electrónico inválido")
    @Size(max = 100, message = "El correo no debe superar 100 caracteres")
    private String email;
    @Size(max = 50, message = "El usuario no debe superar 50 caracteres")
    @Pattern(regexp = "^$|^[a-zA-Z0-9._-]+$", message = "El usuario solo debe contener letras, números, puntos, guiones y guiones bajos")
    private String username;
    @NotBlank
    @Pattern(regexp = "^[0-9]{9}$", message = "El telefono debe contener 9 digitos numericos")
    private String telefono;
    @NotBlank(message = "La direccion es obligatoria")
    @Size(max = 200, message = "La direccion no debe superar 200 caracteres")
    @Pattern(regexp = "^[\\p{L}\\p{N}\\s.,#\\-/°:]+$", message = "La direccion contiene caracteres no permitidos")
    @MeaningfulText(message = "La direccion debe contener texto real, no solo numeros o simbolos")
    private String direccion;
    @NotNull
    private Genero genero;
    private LocalDate fechaNacimiento;
    @Size(max = 500, message = "Las referencias no deben superar 500 caracteres")
    @Pattern(regexp = "^$|(?=.*[\\p{L}\\p{N}])(?=\\S)(?!.*[{}\\[\\]<>*|\\\\^~`=@]).*\\S$", message = "Las referencias contienen caracteres no permitidos")
    @MeaningfulText(message = "Las referencias deben contener texto real, no solo numeros o simbolos")
    private String referencias;
    @Size(max = 500, message = "Las observaciones no deben superar 500 caracteres")
    @Pattern(regexp = "^$|(?=.*[\\p{L}\\p{N}])(?=\\S)(?!.*[{}\\[\\]<>*|\\\\^~`=@]).*\\S$", message = "Las observaciones contienen caracteres no permitidos")
    @MeaningfulText(message = "Las observaciones deben contener texto real, no solo numeros o simbolos")
    private String observaciones;
    private Integer companyId;
    @Size(min = 1, message = "Debe asignar al menos un rol de cliente")
    private Set<Integer> roleIds;
    private Boolean avisoInformado;
    private Boolean consentimientoRecordatorios;
    private Boolean habilitarAccesoPortal;

    @Override
    public String authorizingView() {
        return "VISTA_CLIENTES";
    }

    @Override
    public void maskSensitiveData() {
        email = DataMasking.correo(email);
        telefono = DataMasking.telefono(telefono);
        numeroDocumento = DataMasking.documento(numeroDocumento);
        fechaNacimiento = null;
    }

    @JsonIgnore
    @AssertTrue(message = MayoriaDeEdad.MENSAJE_FECHA_INVALIDA)
    public boolean isFechaNacimientoPlausible() {
        return MayoriaDeEdad.esPlausible(fechaNacimiento, AppClock.today());
    }

    @JsonIgnore
    @AssertTrue(message = MayoriaDeEdad.MENSAJE_MENOR)
    public boolean isPropietarioMayorDeEdad() {
        return !MayoriaDeEdad.esPlausible(fechaNacimiento, AppClock.today())
                || MayoriaDeEdad.esMayor(fechaNacimiento, AppClock.today());
    }

    @AssertTrue(message = "El numero de documento no corresponde al tipo seleccionado")
    public boolean isNumeroDocumentoValido() {
        if (tipoDocumento == null || numeroDocumento == null) return true;
        return switch (tipoDocumento) {
            case DNI -> numeroDocumento.matches("^\\d{8}$");
            case CARNET_EXTRANJERIA -> numeroDocumento.matches("^\\d{9}$");
            case PASAPORTE -> numeroDocumento.matches("^[A-Za-z]\\d{8}$");
        };
    }
}
