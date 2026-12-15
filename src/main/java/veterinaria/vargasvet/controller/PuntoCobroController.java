package veterinaria.vargasvet.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.dto.request.PuntoCobroRequest;
import veterinaria.vargasvet.dto.request.VincularPuntoCobroRequest;
import veterinaria.vargasvet.dto.response.EstadoEquipoResponse;
import veterinaria.vargasvet.dto.response.PuntoCobroResponse;
import veterinaria.vargasvet.dto.request.AsignarCajerosRequest;
import veterinaria.vargasvet.dto.response.AvisoHorarioCajeroResponse;
import veterinaria.vargasvet.dto.response.CajerosDePuntoResponse;
import veterinaria.vargasvet.dto.response.PuntoCobroAsignadoResponse;
import veterinaria.vargasvet.dto.response.ReportePuntoCobroResponse;
import veterinaria.vargasvet.service.CajerosDePuntoService;
import veterinaria.vargasvet.service.PuntoCobroService;
import veterinaria.vargasvet.service.ReportePuntoCobroService;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;

import java.util.List;

@RestController
@RequestMapping("/caja/puntos")
@RequiredArgsConstructor
public class PuntoCobroController {

    private final PuntoCobroService puntoCobroService;
    private final CajerosDePuntoService cajerosDePuntoService;
    private final ReportePuntoCobroService reportePuntoCobroService;

    @GetMapping
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<List<PuntoCobroResponse>>> listar(@RequestParam Integer companyId) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Puntos de cobro recuperados", puntoCobroService.listar(companyId)));
    }

    @GetMapping("/este-equipo")
    @PreAuthorize("@accesoValidator.can('VISTA_CAJA', 'LEER')")
    public ResponseEntity<ApiResponse<EstadoEquipoResponse>> esteEquipo(@RequestParam Integer companyId) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Equipo consultado", puntoCobroService.estadoDeEsteEquipo(companyId)));
    }

    @PostMapping
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<PuntoCobroResponse>> crear(@Valid @RequestBody PuntoCobroRequest request) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Punto de cobro creado",
                puntoCobroService.crear(request.getCompanyId(), request.getNombre())));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<PuntoCobroResponse>> actualizar(@PathVariable Long id,
                                                                      @Valid @RequestBody PuntoCobroRequest request) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Punto de cobro actualizado",
                puntoCobroService.actualizar(request.getCompanyId(), id, request.getNombre(), request.getActiva())));
    }

    @PostMapping("/{id}/vincular")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<PuntoCobroResponse>> vincular(@PathVariable Long id, @RequestParam Integer companyId,
                                                                    @Valid @RequestBody VincularPuntoCobroRequest body,
                                                                    HttpServletRequest request, HttpServletResponse response) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Este equipo quedó registrado como punto de cobro",
                puntoCobroService.vincular(companyId, id, body.nombreEquipo(), request, response)));
    }

    @PostMapping("/{id}/desvincular")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<PuntoCobroResponse>> desvincular(@PathVariable Long id, @RequestParam Integer companyId,
                                                                       HttpServletRequest request, HttpServletResponse response) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Se quitó el equipo del punto de cobro",
                puntoCobroService.desvincular(companyId, id, request, response)));
    }

    @GetMapping("/mios")
    @PreAuthorize("@accesoValidator.can('VISTA_CAJA', 'LEER')")
    public ResponseEntity<ApiResponse<List<PuntoCobroAsignadoResponse>>> mios(@RequestParam Integer companyId) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Puntos de cobro recuperados", cajerosDePuntoService.misPuntos(companyId)));
    }

    @GetMapping("/{id}/reporte")
    @PreAuthorize("@accesoValidator.can('VISTA_CAJA', 'LEER')")
    public ResponseEntity<ApiResponse<ReportePuntoCobroResponse>> reporte(
            @PathVariable Long id, @RequestParam Integer companyId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Reporte recuperado",
                reportePuntoCobroService.reporte(companyId, id, desde, hasta)));
    }

    @GetMapping("/{id}/cajeros")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<CajerosDePuntoResponse>> cajeros(@PathVariable Long id, @RequestParam Integer companyId) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Cajeros recuperados", cajerosDePuntoService.listar(companyId, id)));
    }

    @PutMapping("/{id}/cajeros")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<CajerosDePuntoResponse>> asignarCajeros(
            @PathVariable Long id, @RequestParam Integer companyId, @Valid @RequestBody AsignarCajerosRequest body) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Cajeros actualizados",
                cajerosDePuntoService.reemplazar(companyId, id, body.usuarioIds())));
    }

    @GetMapping("/cajeros/aviso-horario")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<AvisoHorarioCajeroResponse>> avisoDeHorario(
            @RequestParam Integer companyId, @RequestParam Long empleadoId) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Aviso recuperado",
                cajerosDePuntoService.avisoDeHorario(companyId, empleadoId)));
    }
}
