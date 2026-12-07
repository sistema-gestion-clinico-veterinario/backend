package veterinaria.vargasvet.ers.clientes;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import veterinaria.vargasvet.domain.entity.Apoderado;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.HistoriaClinica;
import veterinaria.vargasvet.domain.entity.Mascota;
import veterinaria.vargasvet.domain.entity.Raza;
import veterinaria.vargasvet.domain.entity.Role;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.entity.UsuarioPorRol;
import veterinaria.vargasvet.domain.enums.EstadoAccesoPortalPropietario;
import veterinaria.vargasvet.domain.enums.EspecieMascota;
import veterinaria.vargasvet.domain.enums.Genero;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.domain.enums.SexoMascota;
import veterinaria.vargasvet.domain.enums.TipoDocumentoIdentidad;
import veterinaria.vargasvet.dto.Mail;
import veterinaria.vargasvet.dto.request.ApoderadoRequest;
import veterinaria.vargasvet.dto.request.MascotaRequest;
import veterinaria.vargasvet.dto.response.MascotaResponse;
import veterinaria.vargasvet.dto.response.UserProfileDTO;
import veterinaria.vargasvet.mapper.MascotaMapper;
import veterinaria.vargasvet.mapper.UserMapper;
import veterinaria.vargasvet.repository.ApoderadoRepository;
import veterinaria.vargasvet.repository.CitaRepository;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.repository.HistoriaClinicaRepository;
import veterinaria.vargasvet.repository.MascotaRepository;
import veterinaria.vargasvet.repository.RazaRepository;
import veterinaria.vargasvet.repository.RefreshTokenRepository;
import veterinaria.vargasvet.repository.RoleRepository;
import veterinaria.vargasvet.repository.UsuarioPorRolRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.ApoderadoService;
import veterinaria.vargasvet.service.CompanyRoleProvisioningService;
import veterinaria.vargasvet.service.EmailService;
import veterinaria.vargasvet.service.SessionSecurityService;
import veterinaria.vargasvet.service.MascotaRelacionService;
import veterinaria.vargasvet.service.impl.ApoderadoServiceImpl;
import veterinaria.vargasvet.service.impl.MascotaServiceImpl;
import veterinaria.vargasvet.util.BusinessValidator;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RF17To21Test {

    private UsuarioRepository usuarioRepository;
    private ApoderadoRepository apoderadoRepository;
    private MascotaRepository mascotaRepository;
    private HistoriaClinicaRepository historiaRepository;
    private RoleRepository roleRepository;
    private CompanyRepository companyRepository;
    private RazaRepository razaRepository;
    private UserMapper userMapper;
    private MascotaMapper mascotaMapper;
    private EmailService emailService;
    private veterinaria.vargasvet.service.RoleAssignmentService roleAssignmentService;
    private ApoderadoService invitacionAccesoService;
    private veterinaria.vargasvet.service.PetOwnershipService petOwnershipService;

    @BeforeEach
    void setUp() {
        usuarioRepository = mock(UsuarioRepository.class);
        apoderadoRepository = mock(ApoderadoRepository.class);
        mascotaRepository = mock(MascotaRepository.class);
        historiaRepository = mock(HistoriaClinicaRepository.class);
        roleRepository = mock(RoleRepository.class);
        companyRepository = mock(CompanyRepository.class);
        razaRepository = mock(RazaRepository.class);
        userMapper = mock(UserMapper.class);
        mascotaMapper = mock(MascotaMapper.class);
        emailService = mock(EmailService.class);
        roleAssignmentService = mock(veterinaria.vargasvet.service.RoleAssignmentService.class);
        invitacionAccesoService = mock(ApoderadoService.class);
        petOwnershipService = mock(veterinaria.vargasvet.service.PetOwnershipService.class);
        autenticarEmpresa(7);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("[CP-RF17-01] Lista clientes filtrados, paginados y limitados a la empresa")
    void cpRf1701_listaClientesDeLaEmpresa() {
        Apoderado ana = apoderado(10L, 7, true, "Ana", "Torres", "12345678");
        when(apoderadoRepository.buscar(eq(7), eq("Ana Torres"), eq("1234"), any()))
                .thenReturn(new PageImpl<>(List.of(ana)));

        var page = apoderadoService().listar(null, "  Ana   Torres ", "1234", 0, 5);

        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).getId()).isEqualTo(10L);
        assertThat(page.getContent().get(0).getNombre()).isEqualTo("Ana");
        verify(apoderadoRepository).buscar(eq(7), eq("Ana Torres"), eq("1234"), any());
    }

    @Test
    @DisplayName("[CP-RF18-01] Registra cliente sin enviar acceso mientras no tenga mascota")
    void cpRf1801_registraClienteConActivacionTemporal() {
        Company company = company(7);
        Role role = roleCliente(20, company);
        ApoderadoRequest request = apoderadoRequest(7, role.getId());
        when(companyRepository.findById(7)).thenReturn(Optional.of(company));
        when(roleRepository.findAllById(Set.of(20))).thenReturn(List.of(role));
        when(usuarioRepository.save(any(Usuario.class))).thenAnswer(invocation -> {
            Usuario user = invocation.getArgument(0);
            if (user.getId() == null) user.setId(30);
            return user;
        });
        when(apoderadoRepository.save(any(Apoderado.class))).thenAnswer(invocation -> {
            Apoderado value = invocation.getArgument(0);
            value.setId(40L);
            return value;
        });
        when(userMapper.toProfileDTO(any(Usuario.class))).thenReturn(new UserProfileDTO());
        when(emailService.createMail(anyString(), anyString(), any())).thenReturn(new Mail());

        UserProfileDTO response = apoderadoService().registerApoderado(request);

        ArgumentCaptor<Usuario> userCaptor = ArgumentCaptor.forClass(Usuario.class);
        verify(usuarioRepository, org.mockito.Mockito.atLeastOnce()).save(userCaptor.capture());
        Usuario created = userCaptor.getAllValues().get(0);
        assertThat(created.isActivo()).isFalse();
        assertThat(created.isEmailVerified()).isFalse();
        assertThat(created.getVerificationToken()).isNull();
        assertThat(created.getVerificationTokenExpiresAt()).isNull();
        verify(roleAssignmentService).replaceClientRoles(created, company, Set.of(20));

        ArgumentCaptor<Apoderado> apoderadoCaptor = ArgumentCaptor.forClass(Apoderado.class);
        verify(apoderadoRepository).save(apoderadoCaptor.capture());
        assertThat(apoderadoCaptor.getValue().getCompany().getId()).isEqualTo(7);

        assertThat(response.getApoderadoId()).isEqualTo(40);
        verifyNoInteractions(emailService);
    }

    @Test
    @DisplayName("[CP-RF18-02] Correo existente EN ESTA MISMA EMPRESA (ej. ya es empleado aqui) se une tambien como cliente")
    void cpRf1802_correoExistenteSeUneComoClienteDeNuevaEmpresa() {
        Company company = company(7);
        Role role = roleCliente(20, company);
        ApoderadoRequest request = apoderadoRequest(7, role.getId());
        Usuario existente = new Usuario();
        existente.setId(99);
        existente.setEmail("ana.qa@example.test");
        existente.setCompany(company);

        // Aislamiento total entre empresas: la busqueda de "ya existe" es SOLO dentro de
        // esta misma empresa - nunca cruza contra otras.
        when(usuarioRepository.findByEmailAndCompanyId("ana.qa@example.test", 7)).thenReturn(Optional.of(existente));
        when(companyRepository.findById(7)).thenReturn(Optional.of(company));
        when(roleRepository.findAllById(Set.of(20))).thenReturn(List.of(role));
        when(apoderadoRepository.save(any(Apoderado.class))).thenAnswer(invocation -> {
            Apoderado value = invocation.getArgument(0);
            value.setId(41L);
            return value;
        });
        when(userMapper.toProfileDTO(any(Usuario.class))).thenReturn(new UserProfileDTO());

        UserProfileDTO response = apoderadoService().registerApoderado(request);

        assertThat(response.getApoderadoId()).isEqualTo(41);
        // No se crea una identidad nueva (no hay contraseña temporal ni token de
        // verificacion nuevos) ni se vuelve a chequear el DNI: es la misma persona.
        // usuarioRepository.save SI se llama (replaceClientRoles actualiza sus roles).
        assertThat(existente.getVerificationToken()).isNull();
        // Identidad ya existente uniendose a una empresa nueva: se le avisa por
        // correo (no pasa por el flujo de activacion de cuenta nueva, asi que
        // no tiene otra forma de saber que ahora tiene acceso aqui tambien).
        verifyNoInteractions(emailService);
    }

    @Test
    @DisplayName("[CP-RF18-03] Envía configuración de acceso cuando el propietario ya tiene mascota")
    void cpRf1803_enviaAccesoSoloConMascota() {
        Company company = company(7);
        Apoderado owner = apoderado(40L, 7, false, "Ana", "Prueba", "12345678");
        owner.setEstado(true);
        owner.getUser().setEmail("ana.qa@example.test");
        owner.getUser().setCompany(company);
        owner.setCompany(company);
        owner.setEstadoAccesoPortal(EstadoAccesoPortalPropietario.INVITACION_PENDIENTE);
        Role clientRole = roleCliente(20, company);
        UsuarioPorRol assignment = new UsuarioPorRol();
        assignment.setUsuario(owner.getUser());
        assignment.setRol(clientRole);
        assignment.setCompany(company);
        owner.getUser().getUsuariosPorRol().add(assignment);

        when(apoderadoRepository.findById(40L)).thenReturn(Optional.of(owner));
        when(mascotaRepository.existsByApoderadoIdAndActivoTrue(40L)).thenReturn(true);
        when(usuarioRepository.save(any(Usuario.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(emailService.createMail(anyString(), anyString(), any())).thenReturn(new Mail());

        apoderadoService().enviarInvitacionAccesoSiTieneMascota(40L);

        assertThat(owner.getUser().getVerificationToken()).isNotBlank();
        assertThat(owner.getUser().getVerificationTokenExpiresAt()).isNotNull();
        verify(emailService).sendEmailWithRetry(any(Mail.class), eq("email/welcome-apoderado-template"));
    }

    @Test
    @DisplayName("[CP-RF18-03] Rechaza registrar de nuevo a un cliente ya activo en la MISMA empresa")
    void cpRf1803_rechazaClienteYaActivoEnLaMismaEmpresa() {
        Company company = company(7);
        ApoderadoRequest request = apoderadoRequest(7, 20);
        Usuario existente = new Usuario();
        existente.setId(99);
        existente.setEmail("ana.qa@example.test");
        existente.setCompany(company);
        Apoderado activo = new Apoderado();
        activo.setId(41L);
        activo.setUser(existente);
        activo.setCompany(company);
        activo.setEstado(true);

        when(usuarioRepository.findByEmailAndCompanyId("ana.qa@example.test", 7)).thenReturn(Optional.of(existente));
        when(companyRepository.findById(7)).thenReturn(Optional.of(company));
        when(apoderadoRepository.findByUserIdAndCompanyId(99, 7)).thenReturn(Optional.of(activo));
        when(roleRepository.findAllById(Set.of(20))).thenReturn(List.of(roleCliente(20, company)));

        assertThatThrownBy(() -> apoderadoService().registerApoderado(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ya está registrado y activo en esta empresa");

        verify(apoderadoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF18-04] Un cliente dado de baja no vuelve por el registro: se le reactiva desde la lista y no cambia nada")
    void cpRf1804_unClienteDeBajaNoVuelvePorElRegistro() {
        Company company = company(7);
        Role role = roleCliente(20, company);
        ApoderadoRequest request = apoderadoRequest(7, role.getId());
        Usuario existente = new Usuario();
        existente.setId(99);
        existente.setEmail("ana.qa@example.test");
        existente.setCompany(company);
        Apoderado deBaja = new Apoderado();
        deBaja.setId(41L);
        deBaja.setUser(existente);
        deBaja.setCompany(company);
        deBaja.setEstado(false);
        deBaja.setTipoInactividad(veterinaria.vargasvet.domain.enums.TipoInactividad.BAJA);
        deBaja.setFechaSalida(java.time.LocalDate.now().minusDays(20));

        when(usuarioRepository.findByEmailAndCompanyId("ana.qa@example.test", 7)).thenReturn(Optional.of(existente));
        when(companyRepository.findById(7)).thenReturn(Optional.of(company));
        when(apoderadoRepository.findByUserIdAndCompanyId(99, 7)).thenReturn(Optional.of(deBaja));
        when(roleRepository.findAllById(Set.of(20))).thenReturn(List.of(role));

        assertThatThrownBy(() -> apoderadoService().registerApoderado(request))
                .isInstanceOfSatisfying(veterinaria.vargasvet.exception.ClienteInactivoException.class,
                        error -> assertThat(error.getApoderadoId()).isEqualTo(41L))
                .hasMessageContaining("dado de baja")
                .hasMessageContaining("Reactivar");

        assertThat(deBaja.getEstado()).isFalse();
        assertThat(deBaja.getTipoInactividad()).isEqualTo(veterinaria.vargasvet.domain.enums.TipoInactividad.BAJA);
        verify(apoderadoRepository, never()).save(any(Apoderado.class));
        verify(petOwnershipService, never()).syncPets(any(), any());
    }

    @Test
    @DisplayName("[CP-RF18-05] Un cliente nuevo no necesita restaurar mascotas")
    void cpRf1805_clienteNuevoNoRestauraMascotas() {
        Company company = company(7);
        Role role = roleCliente(20, company);
        ApoderadoRequest request = apoderadoRequest(7, role.getId());
        Usuario existente = new Usuario();
        existente.setId(99);
        existente.setEmail("ana.qa@example.test");
        existente.setCompany(company);

        when(usuarioRepository.findByEmailAndCompanyId("ana.qa@example.test", 7)).thenReturn(Optional.of(existente));
        when(companyRepository.findById(7)).thenReturn(Optional.of(company));
        when(roleRepository.findAllById(Set.of(20))).thenReturn(List.of(role));
        when(apoderadoRepository.save(any(Apoderado.class))).thenAnswer(invocation -> {
            Apoderado value = invocation.getArgument(0);
            value.setId(42L);
            return value;
        });
        when(userMapper.toProfileDTO(any(Usuario.class))).thenReturn(new UserProfileDTO());

        apoderadoService().registerApoderado(request);

        verify(petOwnershipService, never()).syncPets(any(), any());
    }

    @Test
    @DisplayName("[CP-RF20-01] Lista únicamente mascotas filtradas de la empresa autenticada")
    void cpRf2001_listaMascotasAutorizadasConFiltros() {
        Mascota luna = mascota(50L, apoderado(10L, 7, true, "Ana", "Torres", "12345678"));
        MascotaResponse mapped = new MascotaResponse();
        mapped.setId(50L);
        mapped.setNombreCompleto("Luna");
        when(mascotaRepository.buscar(eq(7), eq("Luna"), eq(EspecieMascota.PERRO), eq("Ana"), eq(true), isNull(), any()))
                .thenReturn(new PageImpl<>(List.of(luna)));
        when(mascotaMapper.toResponse(luna)).thenReturn(mapped);

        var page = mascotaService().listar(null, " Luna ", EspecieMascota.PERRO, " Ana ", true, null, 0, 10);

        assertThat(page.getContent()).extracting(MascotaResponse::getId).containsExactly(50L);
        verify(mascotaRepository).buscar(eq(7), eq("Luna"), eq(EspecieMascota.PERRO), eq("Ana"), eq(true), isNull(), any());
    }

    @Test
    @DisplayName("[CP-RF21-01] Registra mascota vinculada al cliente permitiendo peso y foto vacíos")
    void cpRf2101_registraMascotaSinPesoNiFoto() {
        Apoderado owner = apoderado(10L, 7, true, "Ana", "Torres", "12345678");
        owner.getUser().setActivo(false);
        MascotaRequest request = mascotaRequest(10L);
        Raza raza = new Raza();
        raza.setId(5L);
        when(apoderadoRepository.findById(10L)).thenReturn(Optional.of(owner));
        when(razaRepository.findById(5L)).thenReturn(Optional.of(raza));
        when(mascotaRepository.save(any(Mascota.class))).thenAnswer(invocation -> {
            Mascota value = invocation.getArgument(0);
            value.setId(50L);
            return value;
        });
        MascotaResponse mapped = new MascotaResponse();
        mapped.setId(50L);
        when(mascotaMapper.toResponse(any(Mascota.class))).thenReturn(mapped);

        MascotaResponse response = mascotaService().registerMascota(request);

        ArgumentCaptor<Mascota> mascotaCaptor = ArgumentCaptor.forClass(Mascota.class);
        verify(mascotaRepository).save(mascotaCaptor.capture());
        assertThat(mascotaCaptor.getValue().getApoderado()).isSameAs(owner);
        assertThat(mascotaCaptor.getValue().getPeso()).isNull();
        assertThat(mascotaCaptor.getValue().getFotoUrl()).isNull();
        assertThat(mascotaCaptor.getValue().getUuid()).isNotBlank();
        ArgumentCaptor<HistoriaClinica> historiaCaptor = ArgumentCaptor.forClass(HistoriaClinica.class);
        verify(historiaRepository).save(historiaCaptor.capture());
        assertThat(historiaCaptor.getValue().getMascota().getId()).isEqualTo(50L);
        assertThat(response.getId()).isEqualTo(50L);
        verify(invitacionAccesoService).enviarInvitacionAccesoSiTieneMascota(10L);
    }

    @Test
    @DisplayName("[CP-RF21-02] Rechaza mascota con propietario inactivo sin crear relaciones")
    void cpRf2102_rechazaPropietarioInactivoSinPersistir() {
        Apoderado owner = apoderado(10L, 7, false, "Ana", "Torres", "12345678");
        when(apoderadoRepository.findById(10L)).thenReturn(Optional.of(owner));

        assertThatThrownBy(() -> mascotaService().registerMascota(mascotaRequest(10L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dueño inactivo");

        verify(mascotaRepository, never()).save(any());
        verify(historiaRepository, never()).save(any());
    }

    private void preparaAltaExitosa() {
        Company company = company(7);
        when(companyRepository.findById(7)).thenReturn(Optional.of(company));
        when(usuarioRepository.save(any(Usuario.class))).thenAnswer(invocation -> {
            Usuario user = invocation.getArgument(0);
            if (user.getId() == null) user.setId(30);
            return user;
        });
        when(apoderadoRepository.save(any(Apoderado.class))).thenAnswer(invocation -> {
            Apoderado value = invocation.getArgument(0);
            value.setId(40L);
            return value;
        });
        when(userMapper.toProfileDTO(any(Usuario.class))).thenReturn(new UserProfileDTO());
    }

    @Test
    @DisplayName("[CP-RF18-05] Un propietario menor de 18 años no se registra y no se guarda nada")
    void cpRf1805_rechazaPropietarioMenorDeEdad() {
        ApoderadoRequest request = apoderadoRequest(7, 20);
        request.setFechaNacimiento(LocalDate.now().minusYears(18).plusDays(1));

        assertThatThrownBy(() -> apoderadoService().registerApoderado(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mayor de edad");

        verify(usuarioRepository, never()).save(any());
        verify(apoderadoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF18-06] Quien cumple 18 años hoy sí puede registrarse y se guarda su fecha")
    void cpRf1806_aceptaQuienCumpleDieciochoHoy() {
        preparaAltaExitosa();
        ApoderadoRequest request = apoderadoRequest(7, 20);
        LocalDate hoyHaceDieciocho = LocalDate.now().minusYears(18);
        request.setFechaNacimiento(hoyHaceDieciocho);

        apoderadoService().registerApoderado(request);

        ArgumentCaptor<Apoderado> captor = ArgumentCaptor.forClass(Apoderado.class);
        verify(apoderadoRepository).save(captor.capture());
        assertThat(captor.getValue().getFechaNacimiento()).isEqualTo(hoyHaceDieciocho);
    }

    @Test
    @DisplayName("[CP-RF18-07] Sin fecha de nacimiento no se registra al propietario")
    void cpRf1807_exigeFechaDeNacimiento() {
        ApoderadoRequest request = apoderadoRequest(7, 20);
        request.setFechaNacimiento(null);

        assertThatThrownBy(() -> apoderadoService().registerApoderado(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fecha de nacimiento");

        verify(apoderadoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF18-08] Una fecha futura o de hace más de 120 años no es válida")
    void cpRf1808_rechazaFechasImposibles() {
        for (LocalDate fecha : List.of(LocalDate.now().plusDays(1), LocalDate.now().minusYears(121))) {
            ApoderadoRequest request = apoderadoRequest(7, 20);
            request.setFechaNacimiento(fecha);

            assertThatThrownBy(() -> apoderadoService().registerApoderado(request))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("no es válida");
        }
        verify(apoderadoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF18-09] La validación del formulario también rechaza al menor, y un cliente antiguo sin fecha no falla")
    void cpRf1809_validacionDelRequest() {
        try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var validador = factory.getValidator();
            ApoderadoRequest menor = apoderadoRequest(7, 20);
            menor.setFechaNacimiento(LocalDate.now().minusYears(17));
            ApoderadoRequest adulto = apoderadoRequest(7, 20);
            adulto.setFechaNacimiento(LocalDate.now().minusYears(40));
            ApoderadoRequest antiguo = apoderadoRequest(7, 20);
            antiguo.setFechaNacimiento(null);

            assertThat(validador.validate(menor)).extracting(v -> v.getMessage())
                    .contains("El propietario debe ser mayor de edad (18 años cumplidos)");
            assertThat(validador.validate(adulto)).isEmpty();
            assertThat(validador.validate(antiguo)).isEmpty();
        }
    }

    @Test
    @DisplayName("[CP-RF19-05] Editar un cliente antiguo sin fecha exige registrarla; con una fecha de menor, la rechaza")
    void cpRf1905_editarClienteAntiguoExigeFecha() {
        Apoderado ana = apoderado(10L, 7, true, "Ana", "Torres", "12345678");
        when(apoderadoRepository.findByIdAndCompanyId(10L, 7)).thenReturn(Optional.of(ana));
        ApoderadoRequest sinFecha = apoderadoRequest(7, 20);
        sinFecha.setFechaNacimiento(null);
        ApoderadoRequest menor = apoderadoRequest(7, 20);
        menor.setFechaNacimiento(LocalDate.now().minusYears(15));

        assertThatThrownBy(() -> apoderadoService().updateApoderado(10L, sinFecha))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fecha de nacimiento");
        assertThatThrownBy(() -> apoderadoService().updateApoderado(10L, menor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mayor de edad");

        assertThat(ana.getFechaNacimiento()).isNull();
        verify(apoderadoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF19-06] Al editar con una fecha de adulto se guarda; sin enviarla se conserva la existente")
    void cpRf1906_editarGuardaOConservaLaFecha() {
        Apoderado ana = apoderado(10L, 7, true, "Ana", "Torres", "12345678");
        ana.getUser().setEmail("ana.qa@example.test");
        when(apoderadoRepository.findByIdAndCompanyId(10L, 7)).thenReturn(Optional.of(ana));
        when(userMapper.toProfileDTO(any(Usuario.class))).thenReturn(new UserProfileDTO());
        ApoderadoRequest conFecha = apoderadoRequest(7, 20);
        conFecha.setRoleIds(null);
        conFecha.setFechaNacimiento(LocalDate.of(1990, 5, 1));

        apoderadoService().updateApoderado(10L, conFecha);
        assertThat(ana.getFechaNacimiento()).isEqualTo(LocalDate.of(1990, 5, 1));

        conFecha.setFechaNacimiento(null);
        apoderadoService().updateApoderado(10L, conFecha);
        assertThat(ana.getFechaNacimiento()).isEqualTo(LocalDate.of(1990, 5, 1));
    }

    private ApoderadoServiceImpl apoderadoService() {
        ApoderadoServiceImpl service = new ApoderadoServiceImpl(
                usuarioRepository,
                apoderadoRepository,
                mascotaRepository,
                mock(RefreshTokenRepository.class),
                roleAssignmentService,
                companyRepository,
                mock(PasswordEncoder.class, invocation -> "hash-temporal"),
                userMapper,
                mock(BusinessValidator.class),
                emailService,
                mock(AuditLogService.class),
                mock(CompanyRoleProvisioningService.class),
                mock(SessionSecurityService.class),
                mock(veterinaria.vargasvet.service.CompanyMembershipService.class),
                mock(CitaRepository.class),
                mock(veterinaria.vargasvet.repository.UsuarioEmpresaCredencialRepository.class),
                mock(veterinaria.vargasvet.repository.UsuarioPorRolRepository.class),
                mock(veterinaria.vargasvet.repository.PasswordResetTokenRepository.class),
                mock(veterinaria.vargasvet.service.impl.UsuarioContactoService.class),
                petOwnershipService,
                mock(veterinaria.vargasvet.service.AccountClosureGuard.class),
                mock(veterinaria.vargasvet.service.AdministratorProtection.class),
                mock(veterinaria.vargasvet.service.AccessRestoredNotifier.class)
        ,
                org.mockito.Mockito.mock(veterinaria.vargasvet.service.ConsentimientoDatosService.class),
                org.mockito.Mockito.mock(veterinaria.vargasvet.service.ProcedenciaDatosService.class));
        ReflectionTestUtils.setField(service, "appUrl", "https://frontend.test");
        ReflectionTestUtils.setField(service, "defaultCompanyName", "Veterinaria QA");
        ReflectionTestUtils.setField(service, "defaultCompanyLogo", "");
        ReflectionTestUtils.setField(service, "companyEmail", "qa@example.test");
        ReflectionTestUtils.setField(service, "companyPhone", "999999999");
        ReflectionTestUtils.setField(service, "companyAddress", "Dirección QA");
        ReflectionTestUtils.setField(service, "verificationTokenValidityHours", 24L);
        return service;
    }

    private MascotaServiceImpl mascotaService() {
        return new MascotaServiceImpl(
                mascotaRepository,
                apoderadoRepository,
                mock(CitaRepository.class),
                historiaRepository,
                mascotaMapper,
                mock(BusinessValidator.class),
                mock(AuditLogService.class),
                razaRepository,
                invitacionAccesoService,
                mock(MascotaRelacionService.class),
                petOwnershipService
        );
    }

    private ApoderadoRequest apoderadoRequest(Integer companyId, Integer roleId) {
        ApoderadoRequest request = new ApoderadoRequest();
        request.setNombre("Ana");
        request.setApellido("Prueba");
        request.setTipoDocumento(TipoDocumentoIdentidad.DNI);
        request.setNumeroDocumento("12345678");
        request.setEmail("ana.qa@example.test");
        request.setUsername("ana.qa");
        request.setTelefono("999999999");
        request.setDireccion("Avenida Prueba 123");
        request.setGenero(Genero.FEMENINO);
        request.setFechaNacimiento(LocalDate.now().minusYears(30));
        request.setCompanyId(companyId);
        request.setRoleIds(Set.of(roleId));
        return request;
    }

    private MascotaRequest mascotaRequest(Long apoderadoId) {
        MascotaRequest request = new MascotaRequest();
        request.setNombreCompleto("Luna");
        request.setEspecie(EspecieMascota.PERRO);
        request.setRazaId(5L);
        request.setSexo(SexoMascota.HEMBRA);
        request.setFechaNacimiento(LocalDate.now().minusYears(2));
        request.setPeso(null);
        request.setFotoUrl(null);
        request.setApoderadoId(apoderadoId);
        return request;
    }

    private Apoderado apoderado(Long id, Integer companyId, boolean active, String nombre,
                                String apellido, String documento) {
        Usuario user = new Usuario();
        user.setId(id.intValue());
        user.setNombre(nombre);
        user.setApellido(apellido);
        user.setActivo(active);
        user.setCompany(company(companyId));
        Apoderado apoderado = new Apoderado();
        apoderado.setId(id);
        apoderado.setUser(user);
        apoderado.setCompany(company(companyId));
        apoderado.setNumeroDocumento(documento);
        apoderado.setTipoDocumentoIdentidad(TipoDocumentoIdentidad.DNI);
        apoderado.setGenero(Genero.FEMENINO);
        apoderado.setEstado(active);
        return apoderado;
    }

    private Mascota mascota(Long id, Apoderado owner) {
        Mascota mascota = new Mascota();
        mascota.setId(id);
        mascota.setNombreCompleto("Luna");
        mascota.setEspecie(EspecieMascota.PERRO);
        mascota.setApoderado(owner);
        return mascota;
    }

    private Company company(Integer id) {
        Company company = new Company();
        company.setId(id);
        company.setName("Empresa QA " + id);
        company.setActivo(true);
        return company;
    }

    private Role roleCliente(Integer id, Company company) {
        Role role = new Role();
        role.setId(id);
        role.setName("APODERADO QA");
        role.setScope(RoleScope.CLIENT);
        role.setPurpose(RolePurpose.CLIENT_PORTAL);
        role.setActivo(true);
        role.setCompany(company);
        return role;
    }

    private void autenticarEmpresa(Integer companyId) {
        UsuarioPrincipal principal = new UsuarioPrincipal(
                15,
                "qa@empresa.test",
                "",
                List.of(),
                companyId
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }
}
