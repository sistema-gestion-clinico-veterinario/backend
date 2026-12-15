package veterinaria.vargasvet.repository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.CompanyOperatingHour;
import veterinaria.vargasvet.domain.entity.Empleado;
import veterinaria.vargasvet.domain.entity.HorarioEmpleado;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.domain.enums.Genero;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.domain.enums.TipoDocumentoIdentidad;
import veterinaria.vargasvet.dto.request.CompanyOperatingHourDTO;
import veterinaria.vargasvet.dto.response.HorariosAfectadosResponse;
import veterinaria.vargasvet.security.UsuarioPrincipal;
import veterinaria.vargasvet.service.horarios.ImpactoDelHorarioDeLaEmpresa;
import veterinaria.vargasvet.util.AppClock;

import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import(ImpactoDelHorarioDeLaEmpresa.class)
class ImpactoDelHorarioDeLaEmpresaIntegrationTest {

    @Autowired private ImpactoDelHorarioDeLaEmpresa impacto;
    @Autowired private CompanyRepository companyRepository;
    @Autowired private CompanyOperatingHourRepository horariosDeLaEmpresa;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private EmpleadoRepository empleadoRepository;
    @Autowired private HorarioEmpleadoRepository horarioEmpleadoRepository;
    @Autowired private EntityManager entityManager;

    private Company clinica;
    private Company otraClinica;
    private Empleado ana;
    private Empleado inactivo;
    private Empleado ajeno;

    @BeforeEach
    void datos() {
        clinica = clinica("Clinica Uno");
        otraClinica = clinica("Clinica Dos");
        for (DiaSemana dia : DiaSemana.values()) {
            horarioDeLaEmpresa(clinica, dia, "08:00", "22:00");
            horarioDeLaEmpresa(otraClinica, dia, "08:00", "22:00");
        }
        ana = empleado(clinica, "Ana", "Torres", true);
        inactivo = empleado(clinica, "Eva", "Rojas", false);
        ajeno = empleado(otraClinica, "Pedro", "Ajeno", true);
        turno(ana, DiaSemana.LUNES, "14:00", "22:00", true);
        turno(ana, DiaSemana.MARTES, "08:00", "16:00", true);
        turno(ana, DiaSemana.MIERCOLES, "14:00", "22:00", false);
        turno(inactivo, DiaSemana.LUNES, "14:00", "22:00", true);
        turno(ajeno, DiaSemana.LUNES, "14:00", "22:00", true);
        entityManager.flush();
        entityManager.clear();

        UsuarioPrincipal principal = new UsuarioPrincipal(1, "admin@clinica.test", "", List.of(), clinica.getId(),
                2, RoleScope.STAFF, RolePurpose.COMPANY_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bajarElCierreDeLaEmpresaA20SoloSenalaAlEmpleadoActivoConTurnoActivoHastaLas22() {
        HorariosAfectadosResponse resultado = impacto.calcular(clinica.getId(), List.of(propuesto(DiaSemana.LUNES, "08:00", "20:00")));

        assertThat(resultado.empleados()).hasSize(1);
        assertThat(resultado.empleados().get(0).empleadoId()).isEqualTo(ana.getId());
        assertThat(resultado.empleados().get(0).nombre()).isEqualTo("Ana Torres");
        assertThat(resultado.empleados().get(0).turnos()).hasSize(1);
        assertThat(resultado.empleados().get(0).turnos().get(0).horaFin()).isEqualTo("22:00");
    }

    @Test
    void elTurnoInactivoYElDeOtraEmpresaNoCuentan() {
        HorariosAfectadosResponse resultado = impacto.calcular(clinica.getId(), List.of(
                propuesto(DiaSemana.LUNES, "08:00", "20:00"), propuesto(DiaSemana.MIERCOLES, "08:00", "20:00")));

        assertThat(resultado.empleados()).extracting(e -> e.empleadoId()).containsExactly(ana.getId());
        assertThat(resultado.totalTurnos()).isEqualTo(1);
    }

    @Test
    void sinCambiosEnElHorarioNoHayAfectados() {
        assertThat(impacto.calcular(clinica.getId(), List.of(propuesto(DiaSemana.LUNES, "08:00", "22:00"))).empleados()).isEmpty();
    }

    @Test
    void laConsultaDeEmpleadosActivosExcluyeInactivosYOtraEmpresa() {
        assertThat(empleadoRepository.findEmpleadosActivosDelInforme(clinica.getId()))
                .extracting(EmpleadoDelInforme::empleadoId).containsExactly(ana.getId());
        assertThat(empleadoRepository.findEmpleadosActivosDelInforme(otraClinica.getId()))
                .extracting(EmpleadoDelInforme::empleadoId).containsExactly(ajeno.getId());
    }

    private static CompanyOperatingHourDTO propuesto(DiaSemana dia, String apertura, String cierre) {
        CompanyOperatingHourDTO dto = new CompanyOperatingHourDTO();
        dto.setDiaSemana(dia);
        dto.setOpeningTime(LocalTime.parse(apertura));
        dto.setClosingTime(LocalTime.parse(cierre));
        dto.setIsOpen(true);
        return dto;
    }

    private void horarioDeLaEmpresa(Company empresa, DiaSemana dia, String apertura, String cierre) {
        CompanyOperatingHour hora = new CompanyOperatingHour();
        hora.setCompany(empresa);
        hora.setDiaSemana(dia);
        hora.setOpeningTime(LocalTime.parse(apertura));
        hora.setClosingTime(LocalTime.parse(cierre));
        hora.setIsOpen(true);
        horariosDeLaEmpresa.save(hora);
    }

    private void turno(Empleado empleado, DiaSemana dia, String inicio, String fin, boolean activo) {
        HorarioEmpleado fila = new HorarioEmpleado();
        fila.setEmpleado(empleado);
        fila.setFecha(null);
        fila.setDiaSemana(dia);
        fila.setHoraInicio(LocalTime.parse(inicio));
        fila.setHoraFin(LocalTime.parse(fin));
        fila.setActivo(activo);
        fila.setCreatedAt(AppClock.now());
        horarioEmpleadoRepository.save(fila);
    }

    private Company clinica(String nombre) {
        Company company = new Company();
        company.setName(nombre);
        company.setSlug("c-" + UUID.randomUUID());
        company.setRuc("20" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 9));
        company.setActivo(true);
        return companyRepository.save(company);
    }

    private Empleado empleado(Company empresa, String nombre, String apellido, boolean activo) {
        Usuario usuario = new Usuario();
        usuario.setEmail(nombre + "-" + UUID.randomUUID() + "@clinica.test");
        usuario.setUsername(nombre + "-" + UUID.randomUUID());
        usuario.setNombre(nombre);
        usuario.setApellido(apellido);
        usuario.setDni(String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8));
        usuario.setActivo(true);
        usuario.setEmailVerified(true);
        usuario.setCompany(empresa);
        usuario = usuarioRepository.save(usuario);

        Empleado empleado = new Empleado();
        empleado.setUser(usuario);
        empleado.setCompany(empresa);
        empleado.setTipoDocumentoIdentidad(TipoDocumentoIdentidad.DNI);
        empleado.setNumeroDocumentoIdentidad(usuario.getDni());
        empleado.setGenero(Genero.FEMENINO);
        empleado.setEstado(activo);
        return empleadoRepository.saveAndFlush(empleado);
    }
}
