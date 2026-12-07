package veterinaria.vargasvet.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.MovimientoCaja;
import veterinaria.vargasvet.domain.entity.Purchase;
import veterinaria.vargasvet.domain.enums.ConceptoMovimiento;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;
import veterinaria.vargasvet.domain.enums.TipoPurchase;
import veterinaria.vargasvet.dto.response.ComprobanteOperacionResponse;
import veterinaria.vargasvet.dto.response.CuentaCitaResponse;
import veterinaria.vargasvet.dto.response.PagoResponse;
import veterinaria.vargasvet.dto.response.VentaLibreResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.MovimientoCajaRepository;
import veterinaria.vargasvet.repository.PurchaseRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ComprobanteOperacionServiceTest {

    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 12, 6, 10, 0);

    @Mock MovimientoCajaRepository movimientoRepo;
    @Mock PurchaseRepository purchaseRepository;
    @Mock PagoService pagoService;
    @Mock VentaLibreService ventaLibreService;
    @Mock CuentaCitaService cuentaCitaService;

    private ComprobanteOperacionService service;

    @BeforeEach
    void setUp() {
        service = new ComprobanteOperacionService(movimientoRepo, purchaseRepository, pagoService,
                ventaLibreService, cuentaCitaService);
        UsuarioPrincipal principal = new UsuarioPrincipal(10, "ana@example.test", "", List.of(), 7,
                2, RoleScope.STAFF, RolePurpose.COMPANY_ADMIN, 0L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private MovimientoCaja movimiento(ConceptoMovimiento concepto) {
        MovimientoCaja m = new MovimientoCaja();
        m.setId(1L);
        m.setCompanyId(7);
        m.setTipo(TipoMovimiento.INGRESO);
        m.setConcepto(concepto);
        m.setMonto(new BigDecimal("50.00"));
        m.setMetodoPago(MetodoPago.EFECTIVO);
        m.setFecha(AHORA);
        return m;
    }

    private Purchase compra(Long id, TipoPurchase tipo, LocalDateTime creada) {
        Purchase p = new Purchase();
        p.setId(id);
        p.setTipoPurchase(tipo);
        p.setTotal(new BigDecimal("50.00"));
        p.setMetodoPago(MetodoPago.EFECTIVO);
        p.setCreatedAt(creada);
        Company company = new Company();
        company.setId(7);
        p.setCompany(company);
        return p;
    }

    private PagoResponse pago(Long id, Long citaId) {
        PagoResponse r = new PagoResponse();
        r.setId(id);
        r.setCitaId(citaId);
        return r;
    }

    @Test
    void conVinculoExactoDevuelveLaVentaDeProductos() {
        MovimientoCaja m = movimiento(ConceptoMovimiento.VENTA_PRODUCTO);
        m.setPurchaseId(90L);
        when(movimientoRepo.findById(1L)).thenReturn(Optional.of(m));
        when(purchaseRepository.findByIdAndCompanyId(90L, 7)).thenReturn(Optional.of(compra(90L, TipoPurchase.TIENDA, AHORA)));
        VentaLibreResponse venta = new VentaLibreResponse();
        venta.setNumeroVenta("VL-20261206-ABC123");
        when(ventaLibreService.obtenerPorId(90L)).thenReturn(venta);

        ComprobanteOperacionResponse r = service.porMovimiento(1L);

        assertThat(r.getTipo()).isEqualTo("VENTA");
        assertThat(r.getVenta().getNumeroVenta()).isEqualTo("VL-20261206-ABC123");
        assertThat(r.getPago()).isNull();
    }

    @Test
    void conVinculoExactoDevuelveElPagoYLaCuentaDeLaCita() {
        MovimientoCaja m = movimiento(ConceptoMovimiento.PAGO_CITA);
        m.setCitaId(30L);
        m.setPurchaseId(91L);
        when(movimientoRepo.findById(1L)).thenReturn(Optional.of(m));
        when(purchaseRepository.findByIdAndCompanyId(91L, 7)).thenReturn(Optional.of(compra(91L, TipoPurchase.SERVICIO_CITA, AHORA)));
        when(pagoService.obtenerPorId(91L)).thenReturn(pago(91L, 30L));
        CuentaCitaResponse cuenta = new CuentaCitaResponse();
        cuenta.setCitaId(30L);
        when(cuentaCitaService.obtener(30L)).thenReturn(cuenta);

        ComprobanteOperacionResponse r = service.porMovimiento(1L);

        assertThat(r.getTipo()).isEqualTo("CITA");
        assertThat(r.getPago().getId()).isEqualTo(91L);
        assertThat(r.getCuenta().getCitaId()).isEqualTo(30L);
    }

    @Test
    void unMovimientoAntiguoDeVentaSeBuscaPorElNumeroEnLaDescripcion() {
        MovimientoCaja m = movimiento(ConceptoMovimiento.VENTA_PRODUCTO);
        m.setDescripcion("Venta VL-20261101-9F3A2B - Cliente de mostrador");
        when(movimientoRepo.findById(1L)).thenReturn(Optional.of(m));
        when(purchaseRepository.findByNumeroVentaAndCompanyId("VL-20261101-9F3A2B", 7))
                .thenReturn(Optional.of(compra(92L, TipoPurchase.TIENDA, AHORA)));
        when(ventaLibreService.obtenerPorId(92L)).thenReturn(new VentaLibreResponse());

        assertThat(service.porMovimiento(1L).getTipo()).isEqualTo("VENTA");
    }

    @Test
    void unMovimientoAntiguoDeCitaElijeElPagoDelMismoMontoMasCercanoEnElTiempo() {
        MovimientoCaja m = movimiento(ConceptoMovimiento.PAGO_CITA);
        m.setCitaId(30L);
        Purchase lejano = compra(1L, TipoPurchase.SERVICIO_CITA, AHORA.minusDays(2));
        Purchase cercano = compra(2L, TipoPurchase.SERVICIO_CITA, AHORA.minusSeconds(5));
        Purchase otroMonto = compra(3L, TipoPurchase.SERVICIO_CITA, AHORA);
        otroMonto.setTotal(new BigDecimal("20.00"));
        when(movimientoRepo.findById(1L)).thenReturn(Optional.of(m));
        when(purchaseRepository.findByCitaIdAndTipoPurchase(30L, TipoPurchase.SERVICIO_CITA))
                .thenReturn(List.of(lejano, cercano, otroMonto));
        when(pagoService.obtenerPorId(2L)).thenReturn(pago(2L, 30L));
        when(cuentaCitaService.obtener(30L)).thenReturn(new CuentaCitaResponse());

        assertThat(service.porMovimiento(1L).getPago().getId()).isEqualTo(2L);
    }

    @Test
    void sinNingunaCompraAsociadaExplicaPorQueNoHayDetalle() {
        MovimientoCaja m = movimiento(ConceptoMovimiento.PAGO_CITA);
        m.setCitaId(30L);
        when(movimientoRepo.findById(1L)).thenReturn(Optional.of(m));
        when(purchaseRepository.findByCitaIdAndTipoPurchase(30L, TipoPurchase.SERVICIO_CITA)).thenReturn(List.of());

        assertThatThrownBy(() -> service.porMovimiento(1L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("No se encontró el detalle");
    }

    @Test
    void unEgresoNoTieneComprobante() {
        MovimientoCaja m = movimiento(ConceptoMovimiento.GASTO_OPERATIVO);
        m.setTipo(TipoMovimiento.EGRESO);
        when(movimientoRepo.findById(1L)).thenReturn(Optional.of(m));

        assertThatThrownBy(() -> service.porMovimiento(1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no tiene comprobante");
        verify(purchaseRepository, never()).findByIdAndCompanyId(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void elMovimientoDeOtraEmpresaNoSeDevuelve() {
        MovimientoCaja m = movimiento(ConceptoMovimiento.VENTA_PRODUCTO);
        m.setCompanyId(99);
        when(movimientoRepo.findById(1L)).thenReturn(Optional.of(m));

        assertThatThrownBy(() -> service.porMovimiento(1L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void elComprobanteDeUnPagoTraeLaCuentaDeLaCita() {
        when(pagoService.obtenerPorId(91L)).thenReturn(pago(91L, 30L));
        CuentaCitaResponse cuenta = new CuentaCitaResponse();
        cuenta.setCitaId(30L);
        when(cuentaCitaService.obtener(30L)).thenReturn(cuenta);

        ComprobanteOperacionResponse r = service.porPago(91L);

        assertThat(r.getTipo()).isEqualTo("CITA");
        assertThat(r.getCuenta().getCitaId()).isEqualTo(30L);
    }
}
