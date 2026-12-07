package veterinaria.vargasvet.service.impl;

import org.junit.jupiter.api.Test;
import veterinaria.vargasvet.domain.enums.Genero;
import veterinaria.vargasvet.domain.enums.TipoDocumentoIdentidad;
import veterinaria.vargasvet.dto.request.ApoderadoRequest;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class ApoderadoServiceImplProcedenciaTest {

    @Test
    void elAltaCompletaRegistraLosNombresDeTodosLosDatosRecibidos() {
        ApoderadoRequest dto = new ApoderadoRequest();
        dto.setNombre("Ana");
        dto.setApellido("Torres");
        dto.setEmail("ana@example.test");
        dto.setTipoDocumento(TipoDocumentoIdentidad.DNI);
        dto.setNumeroDocumento("12345678");
        dto.setGenero(Genero.FEMENINO);
        dto.setFechaNacimiento(LocalDate.of(1990, 5, 1));
        dto.setTelefono("987654321");
        dto.setDireccion("Av. Los Olivos 123");
        dto.setReferencias("Frente al parque");
        dto.setObservaciones("Prefiere llamadas");

        assertThat(ApoderadoServiceImpl.datosRecibidos(dto)).containsExactly(
                "nombre", "apellido", "correo", "tipo_documento", "numero_documento", "genero",
                "fecha_nacimiento", "telefono", "direccion", "referencias", "observaciones");
    }

    @Test
    void losCamposNulosOEnBlancoNoSeRegistran() {
        ApoderadoRequest dto = new ApoderadoRequest();
        dto.setNombre("Ana");
        dto.setTelefono("   ");
        dto.setObservaciones(null);

        assertThat(ApoderadoServiceImpl.datosRecibidos(dto)).containsExactly("nombre");
    }

    @Test
    void elResultadoNuncaIncluyeLosValoresIngresados() {
        ApoderadoRequest dto = new ApoderadoRequest();
        dto.setNombre("Ana");
        dto.setNumeroDocumento("12345678");
        dto.setEmail("ana@example.test");

        assertThat(String.join(",", ApoderadoServiceImpl.datosRecibidos(dto)))
                .doesNotContain("Ana").doesNotContain("12345678").doesNotContain("ana@example.test");
    }
}
