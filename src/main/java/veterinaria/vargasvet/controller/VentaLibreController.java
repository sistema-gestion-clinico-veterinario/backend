package veterinaria.vargasvet.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.dto.request.VentaLibreRequest;
import veterinaria.vargasvet.dto.response.VentaLibreResponse;
import veterinaria.vargasvet.service.VentaLibreService;

import java.time.LocalDate;

@RestController
@RequestMapping("/ventas-libres")
@RequiredArgsConstructor
public class VentaLibreController {

    private final VentaLibreService ventaLibreService;

    @PostMapping
    @PreAuthorize("@accesoValidator.can('VISTA_CAJA', 'ESCRIBIR')")
    public ResponseEntity<ApiResponse<VentaLibreResponse>> registrar(@Valid @RequestBody VentaLibreRequest request) {
        VentaLibreResponse response = ventaLibreService.registrar(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Venta registrada exitosamente", response));
    }

    @GetMapping
    @PreAuthorize("@accesoValidator.can('VISTA_PAGOS', 'LEER') or @accesoValidator.can('VISTA_CAJA', 'LEER')")
    public ResponseEntity<ApiResponse<Page<VentaLibreResponse>>> listar(
            @RequestParam(required = false) Integer companyId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Ventas recuperadas con éxito",
                ventaLibreService.listar(companyId, desde, hasta, page, size)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@accesoValidator.can('VISTA_PAGOS', 'LEER') or @accesoValidator.can('VISTA_CAJA', 'LEER')")
    public ResponseEntity<ApiResponse<VentaLibreResponse>> obtener(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Venta recuperada con éxito", ventaLibreService.obtenerPorId(id)));
    }
}
