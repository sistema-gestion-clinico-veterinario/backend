package veterinaria.vargasvet.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.Caja;
import veterinaria.vargasvet.domain.entity.CajaCajero;
import veterinaria.vargasvet.domain.entity.Empleado;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.response.CajerosDePuntoResponse;
import veterinaria.vargasvet.dto.response.PuntoCobroAsignadoResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CajaCajeroRepository;
import veterinaria.vargasvet.repository.CajaRepository;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.repository.HorarioDeEmpleado;
import veterinaria.vargasvet.repository.EmpleadoRepository;
import veterinaria.vargasvet.repository.HorarioEmpleadoRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CajerosDePuntoServiceTest {

    private static final int SEDE = 7;

    @Mock CajaRepository cajaRepository;
    @Mock CajaCajeroRepository cajaCajeroRepository;
    @Mock EmpleadoRepository empleadoRepository;
    @Mock UsuarioRepository usuarioRepository;
    @Mock AuditLogService auditLogService;
    @Mock HorarioEmpleadoRepository horarioEmpleadoRepository;

    private CajerosDePuntoService service;

    @BeforeEach
    void setUp() {
        service = new CajerosDePuntoService(cajaRepository, cajaCajeroRepository, empleadoRepository,
                usuarioRepository, auditLogService, new TurnoDeCajero(horarioEmpleadoRepository));
        lenient().when(cajaRepository.findByIdAndCompanyId(1L, SEDE)).thenReturn(Optional.of(caja(1L, "Caja 1")));
        lenient().when(cajaRepository.findByIdAndCompanyId(2L, SEDE)).thenReturn(Optional.of(caja(2L, "Caja 2")));
        lenient().when(cajaRepository.findByCompanyIdOrderByNombreAsc(SEDE))
                .thenReturn(List.of(caja(1L, "Caja 1"), caja(2L, "Caja 2")));
        lenient().when(cajaCajeroRepository.findByCajaId(any())).thenReturn(List.of());
        lenient().when(empleadoRepository.findAllByCompanyId(SEDE)).thenReturn(List.of(
                empleado(21, "Ana", "Pérez", true), empleado(22, "Luis", "Rojas", true),
                empleado(23, "Rosa", "Díaz", false)));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void sesion(RolePurpose purpose, int usuarioId, Integer companyId) {
        UsuarioPrincipal principal = new UsuarioPrincipal(usuarioId, "u" + usuarioId + "@example.test", "", List.of(),
                companyId, 2, RoleScope.STAFF, purpose, 0L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private Caja caja(long id, String nombre) {
        Caja caja = new Caja();
        caja.setId(id);
        caja.setCompanyId(SEDE);
        caja.setNombre(nombre);
        caja.setActiva(true);
        return caja;
    }

    private Empleado empleado(int usuarioId, String nombre, String apellido, boolean activo) {
        Usuario usuario = new Usuario();
        usuario.setId(usuarioId);
        usuario.setNombre(nombre);
        usuario.setApellido(apellido);
        usuario.setEmail(nombre.toLowerCase() + "@example.test");
        Empleado empleado = new Empleado();
        empleado.setUser(usuario);
        empleado.setEstado(activo);
        return empleado;
    }

    private CajaCajero asignacion(long cajaId, int usuarioId) {
        CajaCajero fila = new CajaCajero();
        fila.setCajaId(cajaId);
        fila.setUsuarioId(usuarioId);
        return fila;
    }

    @Test
    void elAdministradorVeTodosLosPuntosDeLaSede() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);

        List<PuntoCobroAsignadoResponse> puntos = service.misPuntos(SEDE);

        assertThat(puntos).extracting(PuntoCobroAsignadoResponse::id).containsExactly(1L, 2L);
    }

    @Test
    void elCajeroVeSoloLosPuntosQueTieneAsignados() {
        sesion(RolePurpose.CUSTOM, 21, SEDE);
        when(cajaCajeroRepository.findByUsuarioIdAndCompanyId(21, SEDE)).thenReturn(List.of(asignacion(2L, 21)));

        List<PuntoCobroAsignadoResponse> puntos = service.misPuntos(SEDE);

        assertThat(puntos).extracting(PuntoCobroAsignadoResponse::id).containsExactly(2L);
    }

    @Test
    void quienNoTieneAsignacionNoVeNingunPunto() {
        sesion(RolePurpose.CUSTOM, 22, SEDE);
        when(cajaCajeroRepository.findByUsuarioIdAndCompanyId(22, SEDE)).thenReturn(List.of());

        assertThat(service.misPuntos(SEDE)).isEmpty();
    }

    @Test
    void elCajeroNoPuedeConsultarUnPuntoQueNoTieneAsignado() {
        sesion(RolePurpose.CUSTOM, 21, SEDE);
        when(cajaCajeroRepository.existsByCajaIdAndUsuarioId(1L, 21)).thenReturn(false);

        assertThatThrownBy(() -> service.puntoVisible(SEDE, 1L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void elCajeroPuedeConsultarUnPuntoAsignado() {
        sesion(RolePurpose.CUSTOM, 21, SEDE);
        when(cajaCajeroRepository.existsByCajaIdAndUsuarioId(1L, 21)).thenReturn(true);

        assertThat(service.puntoVisible(SEDE, 1L).getId()).isEqualTo(1L);
    }

    @Test
    void elAdministradorPuedeConsultarCualquierPuntoSinAsignacion() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);

        assertThat(service.puntoVisible(SEDE, 2L).getId()).isEqualTo(2L);
        verify(cajaCajeroRepository, never()).existsByCajaIdAndUsuarioId(any(), any());
    }

    @Test
    void nadieConsultaPuntosDeOtraSede() {
        sesion(RolePurpose.CUSTOM, 21, 99);

        assertThatThrownBy(() -> service.puntoVisible(SEDE, 1L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unPuntoDeOtraSedeNoSeEncuentra() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);

        assertThatThrownBy(() -> service.puntoVisible(SEDE, 55L))
                .isInstanceOf(veterinaria.vargasvet.exception.ResourceNotFoundException.class);
    }

    @Test
    void solo_el_administrador_asigna_cajeros() {
        sesion(RolePurpose.CUSTOM, 21, SEDE);

        assertThatThrownBy(() -> service.reemplazar(SEDE, 1L, List.of(21)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.listar(SEDE, 1L)).isInstanceOf(AccessDeniedException.class);
        verify(cajaCajeroRepository, never()).save(any());
    }

    @Test
    void listarSeparaAsignadosDeDisponiblesYOmiteAlPersonalInactivo() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(1L, 21)));

        CajerosDePuntoResponse respuesta = service.listar(SEDE, 1L);

        assertThat(respuesta.asignados()).extracting(c -> c.usuarioId()).containsExactly(21);
        assertThat(respuesta.disponibles()).extracting(c -> c.usuarioId()).containsExactly(22);
    }

    @Test
    void reemplazarQuitaLosQueSalenYAgregaLosNuevos() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(1L, 21)));

        service.reemplazar(SEDE, 1L, List.of(22));

        verify(cajaCajeroRepository).deleteByCajaIdAndUsuarioIdIn(eq(1L), anyCollection());
        ArgumentCaptor<CajaCajero> guardada = ArgumentCaptor.forClass(CajaCajero.class);
        verify(cajaCajeroRepository, times(1)).save(guardada.capture());
        assertThat(guardada.getValue().getCajaId()).isEqualTo(1L);
        assertThat(guardada.getValue().getUsuarioId()).isEqualTo(22);
        assertThat(guardada.getValue().getCompanyId()).isEqualTo(SEDE);
        assertThat(guardada.getValue().getAsignadoPor()).isEqualTo("u10@example.test");
    }

    @Test
    void reemplazarNoDuplicaAQuienYaEstabaAsignado() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);
        when(cajaCajeroRepository.findByCajaId(1L)).thenReturn(List.of(asignacion(1L, 21)));

        service.reemplazar(SEDE, 1L, List.of(21, 21));

        verify(cajaCajeroRepository, never()).save(any());
        verify(cajaCajeroRepository, never()).deleteByCajaIdAndUsuarioIdIn(any(), any());
    }

    @Test
    void reemplazarRechazaAQuienNoEsPersonalActivoDeLaSede() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);

        assertThatThrownBy(() -> service.reemplazar(SEDE, 1L, List.of(23)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.reemplazar(SEDE, 1L, List.of(999)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(cajaCajeroRepository, never()).save(any());
    }

    @Test
    void cadaPersonaMuestraSuHorarioYMarcaSinHorarioAQuienNoLoTiene() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);
        Empleado ana = empleado(21, "Ana", "Pérez", true);
        ana.setId(501L);
        Empleado luis = empleado(22, "Luis", "Rojas", true);
        luis.setId(502L);
        when(empleadoRepository.findAllByCompanyId(SEDE)).thenReturn(List.of(ana, luis));
        when(horarioEmpleadoRepository.findVigentesDeLaEmpresa(eq(SEDE), any())).thenReturn(List.of(
                new HorarioDeEmpleado(1L, 501L, null, DiaSemana.LUNES, LocalTime.of(8, 0), LocalTime.of(13, 0), true),
                new HorarioDeEmpleado(2L, 501L, null, DiaSemana.MARTES, LocalTime.of(8, 0), LocalTime.of(13, 0), true)));

        var respuesta = service.listar(SEDE, 1L);

        var porId = respuesta.disponibles().stream().collect(Collectors.toMap(c -> c.usuarioId(), c -> c));
        assertThat(porId.get(21).horario()).isEqualTo("Lun, Mar 08:00–13:00");
        assertThat(porId.get(21).sinHorario()).isFalse();
        assertThat(porId.get(22).horario()).isNull();
        assertThat(porId.get(22).sinHorario()).isTrue();
    }

    @Test
    void elAvisoDeHorarioListaLosPuntosDondeLaPersonaEsCajera() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);
        Empleado ana = empleado(21, "Ana", "Pérez", true);
        ana.setId(501L);
        when(empleadoRepository.findByIdAndCompanyId(501L, SEDE)).thenReturn(Optional.of(ana));
        when(cajaCajeroRepository.findByUsuarioIdAndCompanyId(21, SEDE)).thenReturn(List.of(asignacion(2L, 21)));
        when(horarioEmpleadoRepository.findVigentesDelEmpleado(eq(501L), any())).thenReturn(List.of());

        var aviso = service.avisoDeHorario(SEDE, 501L);

        assertThat(aviso.nombre()).isEqualTo("Ana Pérez");
        assertThat(aviso.puntos()).containsExactly("Caja 2");
        assertThat(aviso.sinHorario()).isTrue();
        assertThat(aviso.horario()).isNull();
    }

    @Test
    void elAvisoDeHorarioNoMencionaPuntosSiNoEsCajera() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);
        Empleado ana = empleado(21, "Ana", "Pérez", true);
        ana.setId(501L);
        when(empleadoRepository.findByIdAndCompanyId(501L, SEDE)).thenReturn(Optional.of(ana));
        when(cajaCajeroRepository.findByUsuarioIdAndCompanyId(21, SEDE)).thenReturn(List.of());
        when(horarioEmpleadoRepository.findVigentesDelEmpleado(eq(501L), any())).thenReturn(List.of());

        assertThat(service.avisoDeHorario(SEDE, 501L).puntos()).isEmpty();
    }

    @Test
    void elAvisoDeHorarioEsSoloParaElAdministrador() {
        sesion(RolePurpose.CUSTOM, 21, SEDE);

        assertThatThrownBy(() -> service.avisoDeHorario(SEDE, 501L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void elAvisoDeHorarioFallaSiElEmpleadoNoEsDeLaSede() {
        sesion(RolePurpose.COMPANY_ADMIN, 10, SEDE);
        when(empleadoRepository.findByIdAndCompanyId(999L, SEDE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.avisoDeHorario(SEDE, 999L)).isInstanceOf(ResourceNotFoundException.class);
    }
}
