package veterinaria.vargasvet.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse;
import veterinaria.vargasvet.exception.MailDeliveryException;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.ApoderadoRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;

import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReenvioMasivoInvitacionesServiceTest {

    @Mock ApoderadoRepository apoderadoRepository;
    @Mock ApoderadoService apoderadoService;
    @Mock AuditLogService auditLogService;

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

    @Test
    void cuentaCadaResultadoPorSeparadoYSigueAunqueUnoFalle() {
        when(apoderadoRepository.idsConInvitacionPendiente(3)).thenReturn(List.of(1L, 2L, 3L, 4L, 5L));
        doNothing().when(apoderadoService).reenviarInvitacion(1L);
        doThrow(new IllegalArgumentException("La invitación se envió hace poco")).when(apoderadoService).reenviarInvitacion(2L);
        doThrow(new MailDeliveryException("sin correo")).when(apoderadoService).reenviarInvitacion(3L);
        doThrow(new ResourceNotFoundException("no existe")).when(apoderadoService).reenviarInvitacion(4L);
        doNothing().when(apoderadoService).reenviarInvitacion(5L);

        ReenvioMasivoInvitacionesResponse resultado = service.reenviarPendientes(null);

        assertThat(resultado.enviadas()).isEqualTo(2);
        assertThat(resultado.omitidas()).isEqualTo(1);
        assertThat(resultado.fallidas()).isEqualTo(2);
        assertThat(resultado.hayMas()).isFalse();
        verify(auditLogService).log(3, "REENVIAR_INVITACIONES_MASIVO", "Clientes",
                "Reenvío de invitaciones pendientes: 2 enviadas, 1 omitidas, 2 con error");
    }

    @Test
    void seDetieneAlLlegarAlMaximoYAvisaQueQuedanMas() {
        List<Long> ids = LongStream.rangeClosed(1, 60).boxed().toList();
        when(apoderadoRepository.idsConInvitacionPendiente(3)).thenReturn(ids);

        ReenvioMasivoInvitacionesResponse resultado = service.reenviarPendientes(null);

        assertThat(resultado.enviadas()).isEqualTo(ReenvioMasivoInvitacionesService.MAXIMO_POR_SOLICITUD);
        assertThat(resultado.hayMas()).isTrue();
        verify(apoderadoService, times(ReenvioMasivoInvitacionesService.MAXIMO_POR_SOLICITUD)).reenviarInvitacion(anyLong());
    }

    @Test
    void losOmitidosPorEsperaNoCuentanParaElMaximoYPermitenLlegarALosSiguientes() {
        List<Long> ids = LongStream.rangeClosed(1, 80).boxed().toList();
        when(apoderadoRepository.idsConInvitacionPendiente(3)).thenReturn(ids);
        for (long id = 1; id <= 50; id++) {
            doThrow(new IllegalArgumentException("espera")).when(apoderadoService).reenviarInvitacion(id);
        }

        ReenvioMasivoInvitacionesResponse resultado = service.reenviarPendientes(null);

        assertThat(resultado.omitidas()).isEqualTo(50);
        assertThat(resultado.enviadas()).isEqualTo(30);
        assertThat(resultado.hayMas()).isFalse();
    }

    @Test
    void sinPendientesNoEnviaNada() {
        when(apoderadoRepository.idsConInvitacionPendiente(3)).thenReturn(List.of());

        ReenvioMasivoInvitacionesResponse resultado = service.reenviarPendientes(null);

        assertThat(resultado).isEqualTo(new ReenvioMasivoInvitacionesResponse(0, 0, 0, false));
        verify(apoderadoService, never()).reenviarInvitacion(anyLong());
    }

    @Test
    void elAdministradorSoloTocaLosPropietariosDeSuClinicaAunqueIndiqueOtra() {
        when(apoderadoRepository.idsConInvitacionPendiente(3)).thenReturn(List.of());

        service.reenviarPendientes(99);

        verify(apoderadoRepository).idsConInvitacionPendiente(3);
        verify(apoderadoRepository, never()).idsConInvitacionPendiente(99);
    }

    @Test
    void elSuperAdministradorDebeIndicarLaClinica() {
        UsuarioPrincipal root = new UsuarioPrincipal(
                9, "root@plataforma.test", "", List.of(), null,
                null, RoleScope.PLATFORM, RolePurpose.PLATFORM_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(root, null, root.getAuthorities()));

        assertThatThrownBy(() -> service.reenviarPendientes(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("companyId");
    }
}
