package veterinaria.vargasvet.util;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class SinTelemetriaDeUsoTest {

    private static final List<String> HERRAMIENTAS_DE_TELEMETRIA = List.of(
            "sentry", "newrelic", "datadog", "opentelemetry", "applicationinsights", "elastic-apm",
            "dynatrace", "appdynamics", "mixpanel", "amplitude", "posthog", "segment.analytics",
            "google-analytics", "hotjar", "heap-analytics");

    @Test
    void laAplicacionNoDeclaraDependenciasDeTelemetriaDeUso() throws IOException {
        String pom = Files.readString(Path.of("pom.xml")).toLowerCase(Locale.ROOT);

        List<String> halladas = HERRAMIENTAS_DE_TELEMETRIA.stream().filter(pom::contains).toList();

        assertThat(halladas)
                .as("El aviso de privacidad declara que no hay telemetría. Si se incorpora, hay que normalizar rutas, "
                        + "excluir identificadores, actualizar el aviso y retirar esta prueba con una decisión explícita")
                .isEmpty();
    }
}
