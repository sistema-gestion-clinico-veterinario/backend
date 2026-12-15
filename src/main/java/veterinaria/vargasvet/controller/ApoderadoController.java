package veterinaria.vargasvet.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.domain.enums.TipoInactividad;
import veterinaria.vargasvet.dto.request.AccountStatusRequest;
import veterinaria.vargasvet.dto.response.ApoderadoEstadoResponse;
import veterinaria.vargasvet.dto.request.ApoderadoRequest;
import veterinaria.vargasvet.dto.request.AltaClienteRequest;
import veterinaria.vargasvet.dto.request.ReenvioInvitacionesRequest;
import veterinaria.vargasvet.dto.response.ApoderadoListResponse;
import veterinaria.vargasvet.dto.response.AltaClienteResponse;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse;
import veterinaria.vargasvet.dto.response.UserProfileDTO;
import veterinaria.vargasvet.dto.response.CitaResponse;
import veterinaria.vargasvet.service.ApoderadoService;
import veterinaria.vargasvet.service.CitaService;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.ClientOnboardingService;
import veterinaria.vargasvet.service.ReenvioMasivoInvitacionesService;

import java.util.List;

@RestController
@RequestMapping("/clients/guardians")
@RequiredArgsConstructor
public class ApoderadoController {

    private final ApoderadoService apoderadoService;
    private final CitaService citaService;
    private final AuditLogService auditLogService;
    private final ClientOnboardingService clientOnboardingService;
    private final ReenvioMasivoInvitacionesService reenvioMasivoInvitacionesService;

    @GetMapping
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'LEER') or @accesoValidator.can('VISTA_CAJA', 'LEER')")
    public ResponseEntity<ApiResponse<Page<ApoderadoListResponse>>> listar(
            @RequestParam(required = false) Integer companyId,
            @RequestParam(required = false) String nombre,
            @RequestParam(required = false) String numeroDocumento,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        Page<ApoderadoListResponse> resultado = apoderadoService.listar(companyId, nombre, numeroDocumento, page, size);
        auditLogService.log(companyId, "CONSULTAR_APODERADOS", "Clientes", "Consultó la lista de propietarios/apoderados.");
        String mensaje = resultado.isEmpty() ? "No se encontraron propietarios" : "Propietarios recuperados con éxito";
        return ResponseEntity.ok(new ApiResponse<>(true, mensaje, resultado));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'LEER')")
    public ResponseEntity<ApiResponse<ApoderadoRequest>> findById(@PathVariable Long id) {
        ApoderadoRequest apoderado = apoderadoService.findById(id);
        auditLogService.log("CONSULTAR_DETALLE_APODERADO", "Clientes", "Consultó el detalle del propietario con ID: " + id + ".");
        return ResponseEntity.ok(new ApiResponse<>(true, "Propietario recuperado con éxito", apoderado));
    }

    @PostMapping
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'ESCRIBIR')")
    public ResponseEntity<ApiResponse<UserProfileDTO>> registerApoderado(@Valid @RequestBody ApoderadoRequest dto) {
        UserProfileDTO profile = apoderadoService.registerApoderado(dto);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Dueño registrado exitosamente", profile));
    }

    @PostMapping("/onboarding")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'ESCRIBIR') and @accesoValidator.can('VISTA_MASCOTAS', 'ESCRIBIR')")
    public ResponseEntity<ApiResponse<AltaClienteResponse>> onboarding(@Valid @RequestBody AltaClienteRequest request) {
        AltaClienteResponse response = clientOnboardingService.registrar(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Cliente y primera mascota registrados exitosamente", response));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<UserProfileDTO>> updateApoderado(@PathVariable Long id, @Valid @RequestBody ApoderadoRequest dto) {
        UserProfileDTO profile = apoderadoService.updateApoderado(id, dto);
        return ResponseEntity.ok(new ApiResponse<>(true, "Datos del dueño actualizados exitosamente", profile));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'ELIMINAR')")
    public ResponseEntity<ApiResponse<ApoderadoEstadoResponse>> eliminar(@PathVariable Long id) {
        ApoderadoEstadoResponse mascotas = apoderadoService.eliminar(id);
        return ResponseEntity.ok(new ApiResponse<>(true,
                "Se dio de baja al cliente. Sus registros se conservan y puedes reactivarlo cuando quieras.", mascotas));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<ApoderadoEstadoResponse>> cambiarEstado(
            @PathVariable Long id, @RequestParam Boolean active,
            @Valid @RequestBody(required = false) AccountStatusRequest request) {
        TipoInactividad tipo = request != null ? request.getTipo() : null;
        ApoderadoEstadoResponse mascotas = apoderadoService.cambiarEstado(
                id, active, tipo, request != null ? request.getReason() : null);
        String mensaje = active ? "Cliente reactivado exitosamente"
                : tipo == TipoInactividad.SUSPENSION ? "Cliente suspendido exitosamente"
                : "Cliente dado de baja exitosamente";
        return ResponseEntity.ok(new ApiResponse<>(true, mensaje, mascotas));
    }

    @PostMapping("/{id}/resend-invitation")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<Void>> reenviarInvitacion(@PathVariable Long id) {
        apoderadoService.reenviarInvitacion(id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Invitación reenviada exitosamente", null));
    }

    @PostMapping("/resend-invitations")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<ReenvioMasivoInvitacionesResponse>> reenviarInvitaciones(
            @RequestParam(required = false) Integer companyId,
            @Valid @RequestBody ReenvioInvitacionesRequest request) {
        ReenvioMasivoInvitacionesResponse lote = reenvioMasivoInvitacionesService.iniciar(companyId, request.ids());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new ApiResponse<>(true, "Envío de invitaciones iniciado", lote));
    }

    @GetMapping("/resend-invitations/{loteId}")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<ReenvioMasivoInvitacionesResponse>> consultarReenvio(@PathVariable Long loteId) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Avance del envío de invitaciones",
                reenvioMasivoInvitacionesService.consultar(loteId)));
    }

    @PostMapping("/{id}/portal-access")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<Void>> habilitarAccesoPortal(@PathVariable Long id) {
        apoderadoService.habilitarAccesoPortal(id);
        return ResponseEntity.ok(new ApiResponse<>(true,
                "Acceso al portal habilitado. Si corresponde, se envió una invitación nueva.", null));
    }

    @DeleteMapping("/{id}/portal-access")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'MODIFICAR')")
    public ResponseEntity<ApiResponse<Void>> revocarAccesoPortal(
            @PathVariable Long id,
            @RequestBody(required = false) java.util.Map<String, String> request) {
        apoderadoService.revocarAccesoPortal(id, request != null ? request.get("reason") : null);
        return ResponseEntity.ok(new ApiResponse<>(true,
                "Acceso al portal revocado. Los datos y antecedentes del propietario se conservaron.", null));
    }

    @GetMapping("/{id}/conflicting-appointments")
    @PreAuthorize("@accesoValidator.can('VISTA_CLIENTES', 'LEER')")
    public ResponseEntity<ApiResponse<List<CitaResponse>>> citasConflictivas(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Citas vigentes recuperadas",
                citaService.listarCitasVigentesPorApoderado(id)));
    }
}
