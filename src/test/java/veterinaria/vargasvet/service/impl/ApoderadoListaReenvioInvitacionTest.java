package veterinaria.vargasvet.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.Apoderado;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.Role;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.entity.UsuarioPorRol;
import veterinaria.vargasvet.domain.enums.EstadoAccesoPortalPropietario;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.response.ApoderadoListResponse;
import veterinaria.vargasvet.repository.ApoderadoRepository;
import veterinaria.vargasvet.repository.MascotaRepository;
import veterinaria.vargasvet.repository.UsuarioEmpresaCredencialRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;
import veterinaria.vargasvet.service.ConsentimientoDatosService;
import veterinaria.vargasvet.service.impl.UsuarioContactoService;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApoderadoListaReenvioInvitacionTest {

    @Mock ApoderadoRepository apoderadoRepository;
    @Mock UsuarioEmpresaCredencialRepository credencialRepository;
    @Mock MascotaRepository mascotaRepository;
    @Mock ConsentimientoDatosService consentimientoDatosService;
    @Mock UsuarioContactoService contactoService;

    @InjectMocks ApoderadoServiceImpl service;

    private Company company;

    @BeforeEach
    void setUp() {
        company = new Company();
        company.setId(3);
        UsuarioPrincipal principal = new UsuarioPrincipal(
                1, "admin@empresa.test", "", List.of(), 3,
                2, RoleScope.STAFF, RolePurpose.COMPANY_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        lenient().when(consentimientoDatosService.usuariosInformados(anyCollection(), eq(3))).thenReturn(Set.of());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Apoderado propietario(long id, int usuarioId, boolean activo, EstadoAccesoPortalPropietario estado) {
        Usuario usuario = new Usuario();
        usuario.setId(usuarioId);
        usuario.setNombre("Persona" + id);
        usuario.setApellido("Prueba");
        usuario.setEmail("p" + id + "@empresa.test");
        usuario.setActivo(false);
        usuario.setEmailVerified(false);
        Role portal = new Role();
        portal.setPurpose(RolePurpose.CLIENT_PORTAL);
        portal.setScope(RoleScope.CLIENT);
        UsuarioPorRol asignacion = new UsuarioPorRol();
        asignacion.setUsuario(usuario);
        asignacion.setCompany(company);
        asignacion.setRol(portal);
        usuario.getUsuariosPorRol().add(asignacion);

        Apoderado apoderado = new Apoderado();
        apoderado.setId(id);
        apoderado.setUser(usuario);
        apoderado.setCompany(company);
        apoderado.setEstado(activo);
        apoderado.setEstadoAccesoPortal(estado);
        return apoderado;
    }

    private ApoderadoListResponse listar(Set<Integer> conContrasenaEnCualquierClinica,
                                         Set<Integer> activadosEnEstaClinica, Set<Long> conMascota,
                                         Apoderado apoderado) {
        Page<Apoderado> pagina = new PageImpl<>(List.of(apoderado));
        when(apoderadoRepository.buscar(eq(3), any(), any(), any(Pageable.class))).thenReturn(pagina);
        when(credencialRepository.usuariosConContrasenaCreada(anyCollection())).thenReturn(conContrasenaEnCualquierClinica);
        when(credencialRepository.usuariosConCredencialListaEnEmpresa(anyCollection(), eq(3))).thenReturn(activadosEnEstaClinica);
        when(mascotaRepository.apoderadosConMascotaActiva(anyCollection())).thenReturn(conMascota);
        return service.listar(3, null, null, 0, 10).getContent().get(0);
    }

    @Test
    void invitacionPendienteConMascotaPermiteReenviar() {
        Apoderado a = propietario(40, 20, true, EstadoAccesoPortalPropietario.INVITACION_PENDIENTE);

        assertThat(listar(Set.of(), Set.of(), Set.of(40L), a).getPuedeReenviarInvitacion()).isTrue();
    }

    @Test
    void quienYaTieneContrasenaEnOtraClinicaPeroNoEnEstaPuedeRecibirLaInvitacion() {
        Apoderado a = propietario(40, 20, true, EstadoAccesoPortalPropietario.INVITACION_PENDIENTE);

        ApoderadoListResponse fila = listar(Set.of(20), Set.of(), Set.of(40L), a);

        assertThat(fila.getCuentaPendiente()).isFalse();
        assertThat(fila.getPuedeReenviarInvitacion()).isTrue();
    }

    @Test
    void quienYaActivoSuCuentaEnEstaClinicaNoRecibeReenvio() {
        Apoderado a = propietario(40, 20, true, EstadoAccesoPortalPropietario.INVITACION_PENDIENTE);

        assertThat(listar(Set.of(20), Set.of(20), Set.of(40L), a).getPuedeReenviarInvitacion()).isFalse();
    }

    @Test
    void unPropietarioDeBajaNoRecibeReenvio() {
        Apoderado a = propietario(40, 20, false, EstadoAccesoPortalPropietario.INVITACION_PENDIENTE);

        assertThat(listar(Set.of(), Set.of(), Set.of(40L), a).getPuedeReenviarInvitacion()).isFalse();
    }

    @Test
    void sinMascotaNoSeOfreceElReenvio() {
        Apoderado a = propietario(40, 20, true, EstadoAccesoPortalPropietario.INVITACION_PENDIENTE);

        assertThat(listar(Set.of(), Set.of(), Set.of(), a).getPuedeReenviarInvitacion()).isFalse();
    }

    @Test
    void conElPortalActivoORevocadoNoSeOfreceElReenvio() {
        for (EstadoAccesoPortalPropietario estado : List.of(EstadoAccesoPortalPropietario.ACTIVO,
                EstadoAccesoPortalPropietario.REVOCADO, EstadoAccesoPortalPropietario.SIN_ACCESO,
                EstadoAccesoPortalPropietario.SUSPENDIDO)) {
            Apoderado a = propietario(40, 20, true, estado);

            assertThat(listar(Set.of(), Set.of(), Set.of(40L), a).getPuedeReenviarInvitacion())
                    .as("estado %s", estado).isFalse();
        }
    }
}
