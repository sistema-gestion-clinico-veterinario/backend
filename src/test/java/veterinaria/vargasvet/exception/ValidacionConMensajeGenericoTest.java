package veterinaria.vargasvet.exception;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.MethodArgumentNotValidException;
import veterinaria.vargasvet.dto.request.ApoderadoRequest;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class ValidacionConMensajeGenericoTest {

    private final GlobalExceptionHandler manejador = new GlobalExceptionHandler();

    @AfterEach
    void restaurarIdioma() {
        LocaleContextHolder.resetLocaleContext();
    }

    private String mensajeAlValidar(ApoderadoRequest solicitud, Locale idioma) throws Exception {
        LocaleContextHolder.setLocale(idioma);
        var validador = new LocalValidatorFactoryBean();
        validador.afterPropertiesSet();
        var resultado = new BeanPropertyBindingResult(solicitud, "apoderadoRequest");
        validador.validate(solicitud, resultado);
        var excepcion = new MethodArgumentNotValidException(null, resultado);
        return manejador.handleValidation(excepcion).getBody().getMessage();
    }

    private ApoderadoRequest solicitudSinTipoDeDocumento() {
        var solicitud = new ApoderadoRequest();
        solicitud.setNombre("Marta");
        solicitud.setApellido("Quispe");
        solicitud.setTipoDocumento(null);
        solicitud.setNumeroDocumento("45123987");
        solicitud.setEmail("marta@ejemplo.test");
        solicitud.setTelefono("987654321");
        solicitud.setDireccion("Av. Prueba 123");
        solicitud.setGenero(veterinaria.vargasvet.domain.enums.Genero.FEMENINO);
        return solicitud;
    }

    @Test
    void unCampoObligatorioSinMensajePropioDiceCualEsEnEspanol() throws Exception {
        String mensaje = mensajeAlValidar(solicitudSinTipoDeDocumento(), Locale.forLanguageTag("es-PE"));

        assertThat(mensaje).contains("'tipoDocumento'").contains("es obligatorio");
    }

    @Test
    void unCampoObligatorioSinMensajePropioNoSeMuestraEnInglesAunqueElNavegadorPidaIngles() throws Exception {
        String mensaje = mensajeAlValidar(solicitudSinTipoDeDocumento(), Locale.ENGLISH);

        assertThat(mensaje).contains("'tipoDocumento'", "es obligatorio").doesNotContain("must not");
    }

    @Test
    void unMensajePropioDeLaValidacionNoSeAlteraNiSeLeAgregaElNombreDelCampo() throws Exception {
        var solicitud = solicitudSinTipoDeDocumento();
        solicitud.setTipoDocumento(veterinaria.vargasvet.domain.enums.TipoDocumentoIdentidad.DNI);
        solicitud.setTelefono("12");

        String mensaje = mensajeAlValidar(solicitud, Locale.forLanguageTag("es-PE"));

        assertThat(mensaje).isEqualTo("El telefono debe contener 9 digitos numericos");
    }
}
