package veterinaria.vargasvet.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.Apoderado;
import veterinaria.vargasvet.domain.entity.Caja;
import veterinaria.vargasvet.domain.entity.Cita;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.Mascota;
import veterinaria.vargasvet.domain.entity.MovimientoCaja;
import veterinaria.vargasvet.domain.entity.Purchase;
import veterinaria.vargasvet.domain.entity.SesionCaja;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.EstadoCita;
import veterinaria.vargasvet.domain.enums.EstadoSesionCaja;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.PaymentStatus;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;
import veterinaria.vargasvet.domain.enums.TipoPurchase;
import veterinaria.vargasvet.dto.request.DevolucionRequest;
import veterinaria.vargasvet.dto.response.DevolucionPendienteResponse;
import veterinaria.vargasvet.dto.response.MovimientoCajaResponse;
import veterinaria.vargasvet.repository.CajaRepository;
import veterinaria.vargasvet.repository.CitaRepository;
import veterinaria.vargasvet.repository.MovimientoCajaRepository;
import veterinaria.vargasvet.repository.PurchaseRepository;
import veterinaria.vargasvet.repository.SesionCajaRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.PuntoCobroService;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CajaServiceImplDevolucionTest {

    @Mock MovimientoCajaRepository movimientoRepo;
    @Mock CitaRepository citaRepository;
    @Mock PurchaseRepository purchaseRepository;
    @Mock SesionCajaRepository sesionCajaRepository;
    @Mock AuditLogService auditLogService;
    @Mock UsuarioRepository usuarioRepository;
    @Mock PuntoCobroService puntoCobroService;
    @Mock CajaRepository cajaRepository;

    private CajaServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CajaServiceImpl(movimientoRepo, citaRepository, purchaseRepository, sesionCajaRepository,
                auditLogService, usuarioRepository, puntoCobroService, cajaRepository,
                org.mockito.Mockito.mock(veterinaria.vargasvet.service.ControlDeTurnoDeCaja.class));
        UsuarioPrincipal principal = new UsuarioPrincipal(10, "ana@example.test", "", List.of(), 7,
                2, RoleScope.STAFF, RolePurpose.COMPANY_ADMIN, 0L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        Caja caja = new Caja();
        caja.setId(3L);
        caja.setCompanyId(7);
        caja.setNombre("Caja 1");
        SesionCaja sesion = new SesionCaja();
        sesion.setId(55L);
        sesion.setEstado(EstadoSesionCaja.ABIERTA);
        lenient().when(puntoCobroService.resolverParaOperar(7)).thenReturn(caja);
        lenient().when(sesionCajaRepository.bloquearPorCajaYEstado(3L, EstadoSesionCaja.ABIERTA)).thenReturn(Optional.of(sesion));
        lenient().when(movimientoRepo.save(any(MovimientoCaja.class))).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Cita citaCancelada(String montoPagado) {
        Company company = new Company();
        company.setId(7);
        Usuario usuario = new Usuario();
        usuario.setCompany(company);
        Apoderado apoderado = new Apoderado();
        apoderado.setUser(usuario);
        apoderado.setCompany(company);
        Mascota mascota = new Mascota();
        mascota.setNombreCompleto("Firulais");
        mascota.setApoderado(apoderado);
        Cita cita = new Cita();
        cita.setId(10L);
        cita.setNumeroCita("C-1");
        cita.setEstado(EstadoCita.CANCELADA);
        cita.setMontoPagado(new BigDecimal(montoPagado));
        cita.setMascota(mascota);
        lenient().when(citaRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(cita));
        lenient().when(citaRepository.findById(10L)).thenReturn(Optional.of(cita));
        return cita;
    }

    private Purchase pago(MetodoPago metodo, String total) {
        Purchase p = new Purchase();
        p.setMetodoPago(metodo);
        p.setTotal(new BigDecimal(total));
        p.setTipoPurchase(TipoPurchase.SERVICIO_CITA);
        p.setPaymentStatus(PaymentStatus.PAID);
        return p;
    }

    private List<Purchase> pagos(Purchase... pagos) {
        List<Purchase> lista = List.of(pagos);
        when(purchaseRepository.findByCitaIdAndTipoPurchaseAndPaymentStatusNot(10L, TipoPurchase.SERVICIO_CITA, PaymentStatus.REFUNDED))
                .thenReturn(lista);
        return lista;
    }

    private DevolucionRequest referencias(Map<MetodoPago, String> valores) {
        DevolucionRequest r = new DevolucionRequest();
        r.setReferencias(valores);
        return r;
    }

    @Test
    void unaDevolucionConPagosMixtosGeneraUnMovimientoPorMetodo() {
        Cita cita = citaCancelada("80.00");
        List<Purchase> lista = pagos(pago(MetodoPago.EFECTIVO, "50.00"), pago(MetodoPago.YAPE, "30.00"));

        List<MovimientoCajaResponse> r = service.registrarDevolucion(10L, referencias(Map.of(MetodoPago.YAPE, "OP-998877")));

        ArgumentCaptor<MovimientoCaja> captor = ArgumentCaptor.forClass(MovimientoCaja.class);
        verify(movimientoRepo, org.mockito.Mockito.times(2)).save(captor.capture());
        List<MovimientoCaja> guardados = captor.getAllValues();
        assertThat(guardados).extracting(MovimientoCaja::getMetodoPago)
                .containsExactlyInAnyOrder(MetodoPago.EFECTIVO, MetodoPago.YAPE);
        MovimientoCaja efectivo = guardados.stream().filter(m -> m.getMetodoPago() == MetodoPago.EFECTIVO).findFirst().orElseThrow();
        MovimientoCaja yape = guardados.stream().filter(m -> m.getMetodoPago() == MetodoPago.YAPE).findFirst().orElseThrow();
        assertThat(efectivo.getMonto()).isEqualByComparingTo("50.00");
        assertThat(efectivo.getReferenciaOperacion()).isNull();
        assertThat(yape.getMonto()).isEqualByComparingTo("30.00");
        assertThat(yape.getReferenciaOperacion()).isEqualTo("OP-998877");
        assertThat(guardados).allSatisfy(m -> {
            assertThat(m.getTipo()).isEqualTo(TipoMovimiento.DEVOLUCION);
            assertThat(m.getSesionCajaId()).isEqualTo(55L);
        });
        assertThat(r).hasSize(2);
        assertThat(cita.getMontoPagado()).isEqualByComparingTo("0");
        assertThat(lista).allSatisfy(p -> assertThat(p.getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED));
        verify(auditLogService).log(eq(7), eq("REGISTRAR_DEVOLUCION_CAJA"), eq("Caja"), any());
    }

    @Test
    void devolverUnPagoDigitalSinNumeroDeOperacionSeRechazaYNoRegistraNada() {
        Cita cita = citaCancelada("30.00");
        pagos(pago(MetodoPago.TARJETA, "30.00"));

        assertThatThrownBy(() -> service.registrarDevolucion(10L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("número de operación de la devolución por tarjeta");

        verify(movimientoRepo, never()).save(any());
        assertThat(cita.getMontoPagado()).isEqualByComparingTo("30.00");
    }

    @Test
    void elNumeroDeOperacionDeLaDevolucionDebeTenerFormatoValido() {
        citaCancelada("30.00");
        pagos(pago(MetodoPago.PLIN, "30.00"));

        assertThatThrownBy(() -> service.registrarDevolucion(10L, referencias(Map.of(MetodoPago.PLIN, "12"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Plin").hasMessageContaining("de 4 a 30 caracteres");
        verify(movimientoRepo, never()).save(any());
    }

    @Test
    void devolverEfectivoNoPideReferenciaNiCuerpo() {
        citaCancelada("40.00");
        pagos(pago(MetodoPago.EFECTIVO, "40.00"));

        List<MovimientoCajaResponse> r = service.registrarDevolucion(10L, null);

        assertThat(r).hasSize(1);
        assertThat(r.get(0).getMetodoPago()).isEqualTo(MetodoPago.EFECTIVO);
        assertThat(r.get(0).getReferenciaOperacion()).isNull();
    }

    @Test
    void siLosPagosNoSumanLoPagadoNoSeAdivinaElMetodo() {
        Cita cita = citaCancelada("100.00");
        pagos(pago(MetodoPago.EFECTIVO, "60.00"));

        assertThatThrownBy(() -> service.registrarDevolucion(10L, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no coinciden");
        verify(movimientoRepo, never()).save(any());
        assertThat(cita.getMontoPagado()).isEqualByComparingTo("100.00");
    }

    @Test
    void laDevolucionPendienteIndicaQueMetodosExigenReferencia() {
        citaCancelada("80.00");
        pagos(pago(MetodoPago.EFECTIVO, "50.00"), pago(MetodoPago.YAPE, "20.00"), pago(MetodoPago.YAPE, "10.00"));

        DevolucionPendienteResponse r = service.devolucionPendiente(10L);

        assertThat(r.getTotal()).isEqualByComparingTo("80.00");
        assertThat(r.getPorMetodo()).hasSize(2);
        DevolucionPendienteResponse.PorMetodo yape = r.getPorMetodo().stream()
                .filter(p -> p.getMetodoPago() == MetodoPago.YAPE).findFirst().orElseThrow();
        assertThat(yape.getMonto()).isEqualByComparingTo("30.00");
        assertThat(yape.isExigeReferencia()).isTrue();
        assertThat(r.getPorMetodo().stream().filter(p -> p.getMetodoPago() == MetodoPago.EFECTIVO).findFirst().orElseThrow()
                .isExigeReferencia()).isFalse();
    }

    @Test
    void soloSeDevuelveSiLaCitaEstaCancelada() {
        Cita cita = citaCancelada("30.00");
        cita.setEstado(EstadoCita.COMPLETADA);

        assertThatThrownBy(() -> service.registrarDevolucion(10L, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("citas canceladas");
    }
}
