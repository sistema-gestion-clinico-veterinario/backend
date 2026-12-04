package veterinaria.vargasvet.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.dto.request.CerrarConsultaRequest;
import veterinaria.vargasvet.dto.request.CierreAdministrativoConsultaRequest;
import veterinaria.vargasvet.dto.request.ConsultaRequest;
import veterinaria.vargasvet.dto.response.ConsultaResponse;
import veterinaria.vargasvet.dto.response.ConsultaCierreRevisionResponse;
import veterinaria.vargasvet.security.AccesoValidator;
import veterinaria.vargasvet.service.ConsultaService;

@RestController
@RequestMapping("/consultations")
@RequiredArgsConstructor
public class ConsultaController {

    private final ConsultaService consultaService;
    private final AccesoValidator accesoValidator;

    @GetMapping("/{id}")
    @PreAuthorize("@accesoValidator.can('VISTA_HISTORIAS', 'LEER')")
    public ResponseEntity<ApiResponse<ConsultaResponse>> getConsultaById(@PathVariable Long id) {
        accesoValidator.validarLeer("VISTA_HISTORIAS");
        ConsultaResponse response = consultaService.getConsultaById(id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Consulta recuperada con éxito", response));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@accesoValidator.can('VISTA_HISTORIAS', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<ConsultaResponse>> updateConsulta(@PathVariable Long id, @Valid @RequestBody ConsultaRequest request) {
        accesoValidator.validarModificar("VISTA_HISTORIAS");
        ConsultaResponse response = consultaService.updateConsulta(id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Historia Clínica guardada exitosamente", response));
    }

    @PatchMapping("/{id}/close")
    @PreAuthorize("@accesoValidator.can('VISTA_HISTORIAS', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<ConsultaResponse>> cerrarConsulta(@PathVariable Long id, @Valid @RequestBody CerrarConsultaRequest request) {
        accesoValidator.validarModificar("VISTA_HISTORIAS");
        ConsultaResponse response = consultaService.cerrarConsulta(id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Historia clínica cerrada exitosamente", response));
    }

    @GetMapping("/{id}/closure-review")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<ConsultaCierreRevisionResponse>> revisarCierre(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Revisión de cierre recuperada", consultaService.revisarCierre(id)));
    }

    @PatchMapping("/{id}/administrative-close")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<ConsultaResponse>> cerrarConsultaAdministrativamente(
            @PathVariable Long id, @Valid @RequestBody CierreAdministrativoConsultaRequest request) {
        ConsultaResponse response = consultaService.cerrarConsultaAdministrativamente(id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Consulta cerrada administrativamente", response));
    }

    @PatchMapping("/{id}/reopen")
    @PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN') or @accesoValidator.hasPurpose('PLATFORM_ADMIN')")
    public ResponseEntity<ApiResponse<ConsultaResponse>> reabrirConsulta(@PathVariable Long id) {
        ConsultaResponse response = consultaService.reabrirConsulta(id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Historia clínica reabierta para edición", response));
    }
}
