package veterinaria.vargasvet.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import veterinaria.vargasvet.domain.enums.PaymentStatus;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.dto.request.PagoRequest;
import veterinaria.vargasvet.dto.request.ReceiptResultRequest;
import veterinaria.vargasvet.dto.response.PagoListResponse;
import veterinaria.vargasvet.dto.response.PagoResponse;
import veterinaria.vargasvet.security.AccesoValidator;
import veterinaria.vargasvet.dto.response.ComprobanteOperacionResponse;
import veterinaria.vargasvet.service.ComprobanteOperacionService;
import veterinaria.vargasvet.service.PagoService;

import java.time.LocalDate;

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PagoController {

    private final PagoService pagoService;
    private final AccesoValidator accesoValidator;
    private final ComprobanteOperacionService comprobanteOperacionService;

    @PostMapping
    @PreAuthorize("@accesoValidator.can('VISTA_PAGOS', 'ESCRIBIR')")
    public ResponseEntity<ApiResponse<PagoResponse>> registrar(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody PagoRequest request) {
        PagoResponse response = pagoService.registrar(request, idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Pago registrado exitosamente", response));
    }

    @PostMapping("/{pagoId}/receipt-result")
    @PreAuthorize("@accesoValidator.can('VISTA_PAGOS', 'ESCRIBIR')")
    public ResponseEntity<ApiResponse<PagoResponse>> reportarComprobante(
            @PathVariable Long pagoId,
            @Valid @RequestBody ReceiptResultRequest request) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Estado del comprobante actualizado",
                pagoService.reportarComprobante(pagoId, request)));
    }

    @GetMapping("/{pagoId}/comprobante")
    @PreAuthorize("@accesoValidator.can('VISTA_PAGOS', 'LEER') or @accesoValidator.can('VISTA_CAJA', 'LEER')")
    public ResponseEntity<ApiResponse<ComprobanteOperacionResponse>> comprobante(@PathVariable Long pagoId) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Comprobante recuperado con éxito",
                comprobanteOperacionService.porPago(pagoId)));
    }

    @GetMapping("/appointment/{appointmentId}")
    @PreAuthorize("@accesoValidator.can('VISTA_PAGOS', 'LEER')")
    public ResponseEntity<ApiResponse<PagoResponse>> obtenerPorCita(@PathVariable("appointmentId") Long citaId) {
        PagoResponse response = pagoService.obtenerPorCita(citaId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Pago recuperado con éxito", response));
    }

    @GetMapping
    @PreAuthorize("@accesoValidator.can('VISTA_PAGOS', 'LEER')")
    public ResponseEntity<ApiResponse<Page<PagoListResponse>>> listarTodos(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) Integer companyId) {
        accesoValidator.validarLeer("VISTA_PAGOS");
        return ResponseEntity.ok(new ApiResponse<>(true, "Historial de pagos recuperado con éxito", pagoService.listarTodos(page, size, companyId)));
    }

    @GetMapping("/portal/my-payments")
    @PreAuthorize("@accesoValidator.can('VISTA_MIS_PAGOS', 'LEER')")
    public ResponseEntity<ApiResponse<Page<PagoListResponse>>> misPagos(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Historial de pagos recuperado con éxito", pagoService.listarMisPagos(page, size)));
    }

    @GetMapping("/history")
    @PreAuthorize("@accesoValidator.can('VISTA_PAGOS', 'LEER')")
    public ResponseEntity<ApiResponse<Page<PagoListResponse>>> listarHistorialPorEmpresa(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) Integer companyId,
            @RequestParam(required = false) Integer clienteId,
            @RequestParam(required = false) Long mascotaId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaDesde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaHasta,
            @RequestParam(required = false) PaymentStatus estado,
            @RequestParam(required = false) MetodoPago metodoPago) {
        accesoValidator.validarLeer("VISTA_PAGOS");
        return ResponseEntity.ok(new ApiResponse<>(true, "Historial de pagos recuperado con éxito",
                pagoService.listarHistorialPorEmpresa(page, size, companyId, clienteId, mascotaId, fechaDesde, fechaHasta, estado, metodoPago)));
    }
}
