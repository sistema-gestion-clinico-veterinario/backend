package veterinaria.vargasvet.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.ReenvioInvitacionesLote;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse.Resultado;
import veterinaria.vargasvet.exception.MailDeliveryException;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.security.ActiveCompanyContext;
import veterinaria.vargasvet.security.UsuarioPrincipal;

import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReenvioMasivoInvitacionesServiceTest {

    @Mock ApoderadoService apoderadoService;
    @Mock AuditLogService auditLogService;
    @Mock LoteReenvioInvitacionesStore lotes;
    @Mock EjecutorReenvioInvitaciones ejecutor;

    @InjectMocks ReenvioMasivoInvitacionesService service;

    @BeforeEach
    void setUp() {
        UsuarioPrincipal principal = new UsuarioPrincipal(
                1, "admin@empresa.test", "", List.of(), 3,
                2, RoleScope.STAFF, RolePurpose.COMPANY_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private ReenvioInvitacionesLote lote(long id) {
        ReenvioInvitacionesLote lote = new ReenvioInvitacionesLote();
        lote.setId(id);
        return lote;
    }

    private ReenvioMasivoInvitacionesResponse enCurso(long id, int total) {
        return new ReenvioMasivoInvitacionesResponse(id, "EN_CURSO", total, 0, 0, 0, 0, List.of());
    }

    @Test
    void iniciarCreaElLoteLoEncolaYRespondeSinEsperarLosCorreos() {
        ReenvioInvitacionesLote creado = lote(7);
        when(lotes.crear(3, 1, 2)).thenReturn(creado);
        when(lotes.respuesta(creado)).thenReturn(enCurso(7, 2));

        ReenvioMasivoInvitacionesResponse respuesta = service.iniciar(null, List.of(10L, 11L));

        assertThat(respuesta.estado()).isEqualTo("EN_CURSO");
        assertThat(respuesta.loteId()).isEqualTo(7);
        verify(ejecutor).ejecutar(any(Runnable.class));
        verify(apoderadoService, never()).reenviarInvitacion(anyLong());
    }

    @Test
    void laTareaEncoladaCorreConLaEmpresaFijadaYProcesaCadaCliente() {
        ReenvioInvitacionesLote creado = lote(7);
        when(lotes.crear(3, 1, 2)).thenReturn(creado);
        when(lotes.respuesta(creado)).thenReturn(enCurso(7, 2));
        when(lotes.registrarAvance(eq(7L), anyInt(), anyInt(), anyInt(), anyList())).thenReturn(true);
        Integer[] empresaVista = new Integer[1];
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return null;
        }).when(ejecutor).ejecutar(any(Runnable.class));
        doAnswer(inv -> {
            empresaVista[0] = ActiveCompanyContext.get();
            return null;
        }).when(apoderadoService).reenviarInvitacion(10L);

        service.iniciar(null, List.of(10L, 11L));

        assertThat(empresaVista[0]).isEqualTo(3);
        verify(apoderadoService).reenviarInvitacion(11L);
        verify(lotes).terminar(7L);
    }

    @Test
    void sinCuposEnElEjecutorMarcaElLoteComoInterrumpidoYAvisa() {
        ReenvioInvitacionesLote creado = lote(7);
        when(lotes.crear(3, 1, 1)).thenReturn(creado);
        doThrow(new TaskRejectedException("lleno")).when(ejecutor).ejecutar(any(Runnable.class));

        assertThatThrownBy(() -> service.iniciar(null, List.of(10L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("demasiados envíos");

        verify(lotes).interrumpir(7L);
    }

    @Test
    void ignoraRepetidosYNulos() {
        ReenvioInvitacionesLote creado = lote(7);
        when(lotes.crear(3, 1, 2)).thenReturn(creado);
        when(lotes.respuesta(creado)).thenReturn(enCurso(7, 2));

        service.iniciar(null, Arrays.asList(7L, 7L, null, 8L));

        verify(lotes).crear(3, 1, 2);
    }

    @Test
    void rechazaMasDeCincuentaClientesSinCrearNada() {
        List<Long> ids = LongStream.rangeClosed(1, 51).boxed().toList();

        assertThatThrownBy(() -> service.iniciar(null, ids))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("50");

        verify(lotes, never()).crear(any(), any(), anyInt());
    }

    @Test
    void sinSeleccionNoCreaNada() {
        assertThatThrownBy(() -> service.iniciar(null, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("al menos un cliente");
        assertThatThrownBy(() -> service.iniciar(null, null))
                .isInstanceOf(IllegalArgumentException.class);

        verify(lotes, never()).crear(any(), any(), anyInt());
    }

    @Test
    void elAdministradorSiempreTrabajaEnSuClinicaAunqueIndiqueOtra() {
        ReenvioInvitacionesLote creado = lote(7);
        when(lotes.crear(3, 1, 1)).thenReturn(creado);

        service.iniciar(99, List.of(10L));

        verify(lotes).crear(3, 1, 1);
    }

    @Test
    void elSuperAdministradorDebeIndicarLaClinicaYSeUsaLaIndicada() {
        UsuarioPrincipal root = new UsuarioPrincipal(
                9, "root@plataforma.test", "", List.of(), null,
                null, RoleScope.PLATFORM, RolePurpose.PLATFORM_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(root, null, root.getAuthorities()));

        assertThatThrownBy(() -> service.iniciar(null, List.of(10L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("companyId");

        ReenvioInvitacionesLote creado = lote(7);
        when(lotes.crear(99, 9, 1)).thenReturn(creado);
        service.iniciar(99, List.of(10L));
        verify(lotes).crear(99, 9, 1);
    }

    @Test
    void procesarInformaElResultadoDeCadaClienteYSigueAunqueUnoFalle() {
        when(lotes.registrarAvance(eq(7L), anyInt(), anyInt(), anyInt(), anyList())).thenReturn(true);
        doNothing().when(apoderadoService).reenviarInvitacion(1L);
        doThrow(new IllegalArgumentException("La invitación se envió hace poco. Podrás reenviarla en 7 minutos"))
                .when(apoderadoService).reenviarInvitacion(2L);
        doThrow(new MailDeliveryException("sin correo")).when(apoderadoService).reenviarInvitacion(3L);
        doThrow(new ResourceNotFoundException("no existe")).when(apoderadoService).reenviarInvitacion(4L);
        doThrow(new RuntimeException("detalle interno")).when(apoderadoService).reenviarInvitacion(5L);

        service.procesar(7L, 3, List.of(1L, 2L, 3L, 4L, 5L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Resultado>> resultados = ArgumentCaptor.forClass(List.class);
        verify(lotes, times(5)).registrarAvance(eq(7L), anyInt(), anyInt(), anyInt(), resultados.capture());
        assertThat(resultados.getValue()).containsExactly(
                new Resultado(1L, "ENVIADA", null),
                new Resultado(2L, "OMITIDA", "La invitación se envió hace poco. Podrás reenviarla en 7 minutos"),
                new Resultado(3L, "FALLIDA", "sin correo"),
                new Resultado(4L, "FALLIDA", "No se encontró el cliente"),
                new Resultado(5L, "FALLIDA", "No se pudo enviar la invitación"));
        verify(lotes).registrarAvance(7L, 1, 1, 3, resultados.getValue());
        verify(lotes).terminar(7L);
        verify(auditLogService).log(3, "REENVIAR_INVITACIONES_MASIVO", "Clientes",
                "Reenvío de invitaciones a clientes seleccionados (5): 1 enviadas, 1 omitidas, 3 con error");
    }

    @Test
    void siElLoteYaNoEstaVigenteDejaDeEnviar() {
        when(lotes.registrarAvance(eq(7L), anyInt(), anyInt(), anyInt(), anyList())).thenReturn(false);

        service.procesar(7L, 3, List.of(1L, 2L, 3L));

        verify(apoderadoService, times(1)).reenviarInvitacion(anyLong());
        verify(lotes, never()).terminar(anyLong());
    }

    @Test
    void siFallaElRegistroDelAvanceElLoteQuedaInterrumpido() {
        when(lotes.registrarAvance(eq(7L), anyInt(), anyInt(), anyInt(), anyList()))
                .thenThrow(new IllegalStateException("base de datos caída"));

        service.procesar(7L, 3, List.of(1L, 2L));

        verify(lotes).interrumpir(7L);
        verify(lotes, never()).terminar(anyLong());
    }

    @Test
    void consultarLimitaAlAdministradorASuClinica() {
        when(lotes.consultar(7L, 3)).thenReturn(enCurso(7, 1));

        assertThat(service.consultar(7L).loteId()).isEqualTo(7);

        verify(lotes).consultar(7L, 3);
    }

    @Test
    void consultarComoSuperAdministradorNoRestringeLaClinica() {
        UsuarioPrincipal root = new UsuarioPrincipal(
                9, "root@plataforma.test", "", List.of(), null,
                null, RoleScope.PLATFORM, RolePurpose.PLATFORM_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(root, null, root.getAuthorities()));
        when(lotes.consultar(7L, null)).thenReturn(enCurso(7, 1));

        service.consultar(7L);

        verify(lotes).consultar(7L, null);
    }
}
