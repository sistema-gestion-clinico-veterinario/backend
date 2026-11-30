package veterinaria.vargasvet.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServicioSaturadoHandlerTest {

    @Test
    void responde503ConReintentoYUnMensajeGenericoSinDatosDeLaPersona() {
        var respuesta = new GlobalExceptionHandler().handleServicioSaturado(new ServicioSaturadoException(4));

        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(respuesta.getHeaders().getFirst("Retry-After")).isEqualTo("4");
        assertThat(respuesta.getBody()).isNotNull();
        assertThat(respuesta.getBody().isSuccess()).isFalse();
        assertThat(respuesta.getBody().getMessage()).isEqualTo(ServicioSaturadoException.MENSAJE);
        assertThat(respuesta.getBody().getData()).isNull();
    }

    @Test
    void noGeneraTrazaDePilaPorqueElRechazoEsEsperadoBajoCarga() {
        assertThat(new ServicioSaturadoException(3).getStackTrace()).isEmpty();
    }

    @Test
    void elTiempoDeReintentoDebeSerPositivo() {
        assertThatThrownBy(() -> new ServicioSaturadoException(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
