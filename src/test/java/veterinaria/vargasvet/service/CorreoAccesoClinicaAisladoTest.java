package veterinaria.vargasvet.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class CorreoAccesoClinicaAisladoTest {

    @Test
    void elCorreoNoRevelaCuentasNiRelacionesConOtrasClinicas() throws Exception {
        try (var recurso = getClass().getResourceAsStream(
                "/templates/email/new-company-access-template.html")) {
            assertThat(recurso).isNotNull();
            String html = new String(recurso.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(html)
                    .doesNotContainIgnoringCase("otras empresas")
                    .doesNotContainIgnoringCase("mismo sistema")
                    .doesNotContainIgnoringCase("cuenta existente")
                    .doesNotContainIgnoringCase("contraseña habitual")
                    .contains("Acceso habilitado")
                    .contains("Portal de clientes");
        }
    }
}
