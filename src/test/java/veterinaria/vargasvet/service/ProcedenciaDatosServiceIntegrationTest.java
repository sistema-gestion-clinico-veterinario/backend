package veterinaria.vargasvet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.ProcedenciaDatoPersonal;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.AudienciaAvisoPrivacidad;
import veterinaria.vargasvet.domain.enums.CanalConsentimiento;
import veterinaria.vargasvet.domain.enums.EventoProcedencia;
import veterinaria.vargasvet.domain.enums.FuenteDatoPersonal;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.request.CamposAvisoPrivacidad;
import veterinaria.vargasvet.dto.request.PublicarAvisoPrivacidadRequest;
import veterinaria.vargasvet.dto.response.ProcedenciaDatoResponse;
import veterinaria.vargasvet.repository.ApoderadoRepository;
import veterinaria.vargasvet.repository.AvisoPrivacidadRepository;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.repository.ConsentimientoDatosRepository;
import veterinaria.vargasvet.repository.ProcedenciaDatoPersonalRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DataJpaTest
class ProcedenciaDatosServiceIntegrationTest {

    @Autowired private CompanyRepository companyRepository;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private ApoderadoRepository apoderadoRepository;
    @Autowired private AvisoPrivacidadRepository avisoRepository;
    @Autowired private ConsentimientoDatosRepository consentimientoRepository;
    @Autowired private ProcedenciaDatoPersonalRepository procedenciaRepository;

    private ProcedenciaDatosService service;
    private ConsentimientoDatosService consentimientos;
    private Company clinica;
    private Company otraClinica;
    private Usuario cliente;
    private Usuario recepcion;

    @BeforeEach
    void setUp() {
        CompanyComplianceService compliance = veterinaria.vargasvet.testutil.CompanyComplianceTestFixture
                .controlesSoftvetHabilitados();
        AvisoPrivacidadService avisos = new AvisoPrivacidadService(avisoRepository, companyRepository,
                mock(AuditLogService.class), new ObjectMapper(), compliance);
        CompanyMembershipService membership = mock(CompanyMembershipService.class);
        when(membership.hasAnyMembership(anyInt(), anyInt())).thenAnswer(invocation -> {
            Integer usuarioId = invocation.getArgument(0);
            Integer companyId = invocation.getArgument(1);
            return usuarioRepository.findById(usuarioId)
                    .map(u -> u.getCompany() != null && companyId.equals(u.getCompany().getId())).orElse(false);
        });
        consentimientos = new ConsentimientoDatosService(consentimientoRepository, avisoRepository, usuarioRepository,
                apoderadoRepository, mock(AuditLogService.class), membership,
                mock(AvisoPrivacidadEntregaService.class), compliance);
        service = new ProcedenciaDatosService(procedenciaRepository, consentimientoRepository, usuarioRepository);

        clinica = empresa("Clínica Patitas");
        otraClinica = empresa("Clínica Garras");
        cliente = persona("cliente", clinica);
        recepcion = persona("recepcion", clinica);
        publicarAviso(clinica);
        actuarComo(recepcion, clinica);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void elAltaPorElPersonalQuedaConActorFuenteFinalidadYSoloLosNombresDeLosDatos() {
        consentimientos.registrarEnterado(cliente.getId(), clinica.getId(),
                AudienciaAvisoPrivacidad.PROPIETARIOS_Y_AUTORIZADOS, CanalConsentimiento.PRESENCIAL,
                recepcion.getId(), null, null);

        service.registrar(cliente, clinica.getId(), EventoProcedencia.ALTA, List.of("nombre", "telefono", "direccion"));

        List<ProcedenciaDatoResponse> registros = service.listar(cliente.getId(), clinica.getId());
        assertThat(registros).hasSize(1);
        ProcedenciaDatoResponse registro = registros.get(0);
        assertThat(registro.evento()).isEqualTo("ALTA");
        assertThat(registro.fuente()).isEqualTo(FuenteDatoPersonal.INGRESADO_POR_PERSONAL.name());
        assertThat(registro.actor()).isEqualTo("recepcion Test");
        assertThat(registro.datos()).containsExactly("nombre", "telefono", "direccion");
        assertThat(registro.finalidad()).contains("atención veterinaria");
        assertThat(registro.avisoInformado()).isTrue();
        assertThat(registro.avisoVersion()).isEqualTo(1);
        assertThat(registro.registradoEn()).isNotNull();
    }

    @Test
    void sinConstanciaDelAvisoElRegistroLoIndica() {
        service.registrar(cliente, clinica.getId(), EventoProcedencia.ALTA, List.of("nombre"));

        ProcedenciaDatoResponse registro = service.listar(cliente.getId(), clinica.getId()).get(0);

        assertThat(registro.avisoInformado()).isFalse();
        assertThat(registro.avisoVersion()).isNull();
    }

    @Test
    void siElTitularIngresaSusPropiosDatosLaFuenteEsElTitular() {
        actuarComo(cliente, clinica);

        service.registrar(cliente, clinica.getId(), EventoProcedencia.ACTUALIZACION, List.of("telefono"));

        assertThat(service.listar(cliente.getId(), clinica.getId()).get(0).fuente())
                .isEqualTo(FuenteDatoPersonal.INGRESADO_POR_EL_TITULAR.name());
    }

    @Test
    void noGuardaValoresPersonalesSoloLosNombresDeLosCampos() {
        service.registrar(cliente, clinica.getId(), EventoProcedencia.ALTA, List.of("nombre", "correo"));

        ProcedenciaDatoPersonal guardado = procedenciaRepository.findAll().get(0);

        assertThat(guardado.getDatos()).isEqualTo("nombre,correo")
                .doesNotContain(cliente.getEmail()).doesNotContain(cliente.getNombre() + " ");
    }

    @Test
    void sinDatosNoSeRegistraNada() {
        service.registrar(cliente, clinica.getId(), EventoProcedencia.ACTUALIZACION, List.of());

        assertThat(procedenciaRepository.count()).isZero();
    }

    @Test
    void otraClinicaNoVeLosRegistros() {
        service.registrar(cliente, clinica.getId(), EventoProcedencia.ALTA, List.of("nombre"));

        assertThat(service.listar(cliente.getId(), otraClinica.getId())).isEmpty();
    }

    @Test
    void laConsultaDevuelveLosMasRecientesPrimeroYConTope() {
        for (int i = 0; i < ProcedenciaDatosService.MAXIMO_DE_REGISTROS + 5; i++) {
            service.registrar(cliente, clinica.getId(), EventoProcedencia.ACTUALIZACION, List.of("campo" + i));
        }

        List<ProcedenciaDatoResponse> registros = service.listar(cliente.getId(), clinica.getId());

        assertThat(registros).hasSize(ProcedenciaDatosService.MAXIMO_DE_REGISTROS);
        assertThat(registros.get(0).datos()).containsExactly("campo" + (ProcedenciaDatosService.MAXIMO_DE_REGISTROS + 4));
    }

    private void actuarComo(Usuario usuario, Company empresa) {
        UsuarioPrincipal principal = new UsuarioPrincipal(usuario.getId(), usuario.getEmail(), "",
                List.of(), empresa.getId(), 2, RoleScope.STAFF, RolePurpose.COMPANY_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private Company empresa(String nombre) {
        Company company = new Company();
        company.setName(nombre);
        company.setSlug("clinica-" + UUID.randomUUID());
        company.setRuc("20" + System.nanoTime());
        company.setActivo(true);
        return companyRepository.saveAndFlush(company);
    }

    private Usuario persona(String prefijo, Company empresa) {
        Usuario usuario = new Usuario();
        usuario.setEmail(prefijo + "-" + UUID.randomUUID() + "@example.test");
        usuario.setUsername(prefijo + "-" + UUID.randomUUID());
        usuario.setNombre(prefijo);
        usuario.setApellido("Test");
        usuario.setCompany(empresa);
        usuario.setActivo(true);
        return usuarioRepository.saveAndFlush(usuario);
    }

    private void publicarAviso(Company empresa) {
        CamposAvisoPrivacidad campos = new CamposAvisoPrivacidad("Clínica S.A.C.", "20123456789", "Av. Clientes 100, Lima",
                "privacidad@clinica.test", null, null, List.of("Atender a su mascota"), List.of("Nombres y apellidos"),
                List.of(), List.of("El personal de la clínica"), "No se transfieren datos fuera del Perú",
                "Mientras sea cliente");
        PublicarAvisoPrivacidadRequest request = new PublicarAvisoPrivacidadRequest();
        request.setAudiencia(AudienciaAvisoPrivacidad.PROPIETARIOS_Y_AUTORIZADOS);
        request.setCampos(campos);
        request.setConfirmoRevisionLegal(true);
        new AvisoPrivacidadService(avisoRepository, companyRepository, mock(AuditLogService.class),
                new ObjectMapper(), veterinaria.vargasvet.testutil.CompanyComplianceTestFixture.controlesSoftvetHabilitados())
                .publicar(empresa.getId(), request);
    }
}
