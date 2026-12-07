package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.MovimientoCaja;
import veterinaria.vargasvet.domain.entity.Purchase;
import veterinaria.vargasvet.domain.enums.ConceptoMovimiento;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;
import veterinaria.vargasvet.domain.enums.TipoPurchase;
import veterinaria.vargasvet.dto.response.ComprobanteOperacionResponse;
import veterinaria.vargasvet.dto.response.PagoResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.MovimientoCajaRepository;
import veterinaria.vargasvet.repository.PurchaseRepository;
import veterinaria.vargasvet.security.SecurityUtils;

import java.time.Duration;
import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ComprobanteOperacionService {

    private static final Pattern NUMERO_VENTA = Pattern.compile("VL-\\d{8}-[A-Z0-9]{6}");

    private final MovimientoCajaRepository movimientoRepo;
    private final PurchaseRepository purchaseRepository;
    private final PagoService pagoService;
    private final VentaLibreService ventaLibreService;
    private final CuentaCitaService cuentaCitaService;

    @Transactional(readOnly = true)
    public ComprobanteOperacionResponse porPago(Long pagoId) {
        return deCita(pagoService.obtenerPorId(pagoId));
    }

    @Transactional(readOnly = true)
    public ComprobanteOperacionResponse porMovimiento(Long movimientoId) {
        MovimientoCaja movimiento = movimientoRepo.findById(movimientoId)
                .filter(this::esDeMiEmpresa)
                .orElseThrow(() -> new ResourceNotFoundException("Movimiento no encontrado"));
        if (movimiento.getTipo() != TipoMovimiento.INGRESO) {
            throw new IllegalArgumentException("Este movimiento no tiene comprobante");
        }
        Purchase compra = resolverCompra(movimiento).orElseThrow(() -> new ResourceNotFoundException(
                "No se encontró el detalle de esta operación. Es posible que se haya registrado antes de que el sistema guardara ese vínculo."));
        return compra.getTipoPurchase() == TipoPurchase.TIENDA
                ? deVenta(compra.getId())
                : deCita(pagoService.obtenerPorId(compra.getId()));
    }

    private boolean esDeMiEmpresa(MovimientoCaja movimiento) {
        return SecurityUtils.isSuperAdmin() || movimiento.getCompanyId().equals(SecurityUtils.getCurrentCompanyId());
    }

    private Optional<Purchase> resolverCompra(MovimientoCaja movimiento) {
        if (movimiento.getPurchaseId() != null) {
            return purchaseRepository.findByIdAndCompanyId(movimiento.getPurchaseId(), movimiento.getCompanyId());
        }
        if (movimiento.getConcepto() == ConceptoMovimiento.VENTA_PRODUCTO && movimiento.getDescripcion() != null) {
            Matcher coincidencia = NUMERO_VENTA.matcher(movimiento.getDescripcion());
            return coincidencia.find()
                    ? purchaseRepository.findByNumeroVentaAndCompanyId(coincidencia.group(), movimiento.getCompanyId())
                    : Optional.empty();
        }
        if (movimiento.getConcepto() == ConceptoMovimiento.PAGO_CITA && movimiento.getCitaId() != null) {
            return purchaseRepository.findByCitaIdAndTipoPurchase(movimiento.getCitaId(), TipoPurchase.SERVICIO_CITA).stream()
                    .filter(p -> p.getCompany() != null && movimiento.getCompanyId().equals(p.getCompany().getId()))
                    .filter(p -> p.getTotal() != null && p.getTotal().compareTo(movimiento.getMonto()) == 0)
                    .filter(p -> p.getMetodoPago() == movimiento.getMetodoPago())
                    .min(Comparator.comparing(p -> Duration.between(p.getCreatedAt(), movimiento.getFecha()).abs()));
        }
        return Optional.empty();
    }

    private ComprobanteOperacionResponse deCita(PagoResponse pago) {
        ComprobanteOperacionResponse respuesta = new ComprobanteOperacionResponse();
        respuesta.setTipo("CITA");
        respuesta.setPago(pago);
        respuesta.setCuenta(cuentaCitaService.obtener(pago.getCitaId()));
        return respuesta;
    }

    private ComprobanteOperacionResponse deVenta(Long ventaId) {
        ComprobanteOperacionResponse respuesta = new ComprobanteOperacionResponse();
        respuesta.setTipo("VENTA");
        respuesta.setVenta(ventaLibreService.obtenerPorId(ventaId));
        return respuesta;
    }
}
