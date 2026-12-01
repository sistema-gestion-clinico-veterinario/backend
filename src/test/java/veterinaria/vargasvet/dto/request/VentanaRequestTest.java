package veterinaria.vargasvet.dto.request;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import veterinaria.vargasvet.domain.enums.MenuPresentation;

import static org.assertj.core.api.Assertions.assertThat;

class VentanaRequestTest {

    private final Validator validador = Validation.buildDefaultValidatorFactory().getValidator();
    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json().build();

    private VentanaRequest valida() {
        return new VentanaRequest("CLINICA", "Clínica", "Atencion", 2, true, "pets", MenuPresentation.GROUPED);
    }

    @Test
    void unaPeticionCompletaEsValida() {
        assertThat(validador.validate(valida())).isEmpty();
    }

    @Test
    void elCodigoEsObligatorioYSoloAceptaLetrasNumerosGuionesYEspacios() {
        assertThat(validador.validate(new VentanaRequest(" ", "Clínica", null, 0, true, null, null))).isNotEmpty();
        assertThat(validador.validate(new VentanaRequest("AB", "Clínica", null, 0, true, null, null))).isNotEmpty();
        assertThat(validador.validate(new VentanaRequest("CLI<>NICA", "Clínica", null, 0, true, null, null))).isNotEmpty();
    }

    @Test
    void elNombreEsObligatorioYElOrdenNoPuedeSerNegativo() {
        assertThat(validador.validate(new VentanaRequest("CLINICA", "", null, 0, true, null, null))).isNotEmpty();
        assertThat(validador.validate(new VentanaRequest("CLINICA", "Clínica", null, -1, true, null, null))).isNotEmpty();
    }

    @Test
    void losCamposOmitidosTomanLosValoresPorDefecto() {
        VentanaRequest minima = new VentanaRequest("CLINICA", "Clínica", null, null, null, null, null);

        assertThat(validador.validate(minima)).isEmpty();
        assertThat(minima.ordenOCero()).isZero();
        assertThat(minima.activoPorDefecto()).isTrue();
        assertThat(minima.presentacionOAgrupada()).isEqualTo(MenuPresentation.GROUPED);
    }

    @Test
    void unCuerpoConIdentificadorOVistasNoLosTransmiteAlServicio() throws Exception {
        VentanaRequest leida = mapper.readValue(
                "{\"id\":99,\"codigo\":\"CLINICA\",\"nombre\":\"Clínica\",\"vistas\":[{\"id\":1}]}", VentanaRequest.class);

        assertThat(leida.codigo()).isEqualTo("CLINICA");
        assertThat(leida.nombre()).isEqualTo("Clínica");
    }
}
