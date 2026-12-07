package veterinaria.vargasvet.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import veterinaria.vargasvet.BaseDesechableDePruebas;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class NombreDeAplicacionDelPoolTest {

    private static final String CLAVE = "spring.datasource.hikari.data-source-properties.ApplicationName";

    private static StandardEnvironment entorno(Map<String, Object> variables) throws Exception {
        Properties propiedades = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            propiedades.load(in);
        }
        StandardEnvironment entorno = new StandardEnvironment();
        entorno.getPropertySources().addFirst(new MapPropertySource("variables", variables));
        entorno.getPropertySources().addLast(new MapPropertySource("archivo", Map.copyOf(
                propiedades.entrySet().stream().collect(java.util.stream.Collectors.toMap(
                        e -> e.getKey().toString(), e -> (Object) e.getValue().toString())))));
        return entorno;
    }

    @Test
    void sinVariableElPoolSeIdentificaComoLaApi() throws Exception {
        assertThat(entorno(Map.of()).getProperty(CLAVE)).isEqualTo("vetsoft-api");
    }

    @Test
    void cadaInstanciaPuedeNombrarSuPoolConUnaVariable() throws Exception {
        assertThat(entorno(Map.of("DB_APPLICATION_NAME", "vetsoft-api-b")).getProperty(CLAVE)).isEqualTo("vetsoft-api-b");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "FLYWAY_TEST_URL", matches = ".+")
    void lasConexionesDelPoolLlevanEseNombreEnPostgres() throws Exception {
        String url = System.getenv("FLYWAY_TEST_URL");
        BaseDesechableDePruebas.exigir(url);
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(System.getenv().getOrDefault("FLYWAY_TEST_USER", "postgres"));
        config.setPassword(System.getenv().getOrDefault("FLYWAY_TEST_PASSWORD", ""));
        config.setMaximumPoolSize(2);
        config.addDataSourceProperty("ApplicationName", entorno(Map.of("DB_APPLICATION_NAME", "vetsoft-api-prueba")).getProperty(CLAVE));
        try (HikariDataSource pool = new HikariDataSource(config)) {
            String nombre = new JdbcTemplate(pool).queryForObject("SHOW application_name", String.class);
            assertThat(nombre).isEqualTo("vetsoft-api-prueba");
        }
    }
}
