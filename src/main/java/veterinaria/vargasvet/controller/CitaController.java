package veterinaria.vargasvet.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import veterinaria.vargasvet.domain.enums.EstadoCita;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.dto.request.CitaRequest;
import veterinaria.vargasvet.dto.request.CitaReprogramacionRequest;
import veterinaria.vargasvet.dto.request.CitaReasignacionVeterinarioRequest;
import veterinaria.vargasvet.dto.response.CitaResponse;
import veterinaria.vargasvet.dto.response.AgendaCountersResponse;
import veterinaria.vargasvet.dto.response.RecordatorioWhatsAppResponse;
import veterinaria.vargasvet.security.AccesoValidator;
import veterinaria.vargasvet.service.CitaService;
import veterinaria.vargasvet.service.AuditLogService;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/appointments")
@RequiredArgsConstructor
public class CitaController {

    private final CitaService citaService;
    private final AuditLogService auditLogService;
    private final AccesoValidator accesoValidator;
    private final veterinaria.vargasvet.service.CitaReservaRapidaService reservaRapidaService;

    @GetMapping("/availability")
    public ResponseEntity<ApiResponse<List<String>>> getAdminDisponibilidad(
            @RequestParam Long empleadoId,
            @RequestParam String fecha,
            @RequestParam Long servicioId,
            @RequestParam(required = false) Boolean esEmergencia,
            @RequestParam(required = false) Long excludeCitaId) {
        accesoValidator.validarLeer("VISTA_CITAS_AGENDA");
        List<String> slots = citaService.getAdminDisponibilidad(empleadoId, fecha, servicioId, esEmergencia != null && esEmergencia, excludeCitaId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Disponibilidad recuperada con éxito", slots));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<Page<CitaResponse>>> listar(
            @RequestParam(required = false) Integer companyId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaDesde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaHasta,
            @RequestParam(required = false) EstadoCita estado,
            @RequestParam(required = false) Long veterinarioId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        accesoValidator.validarLeer("VISTA_CITAS_AGENDA");
        Page<CitaResponse> resultado = citaService.listar(
                companyId, fecha, fechaDesde, fechaHasta, estado, veterinarioId, page, size);
        auditLogService.log(companyId, "CONSULTAR_CITAS", "Citas", "Consultó la lista de citas.");
        String mensaje = resultado.isEmpty() ? "No se encontraron citas" : "Citas recuperadas con éxito";
        return ResponseEntity.ok(new ApiResponse<>(true, mensaje, resultado));
    }

    @GetMapping("/counters")
    public ResponseEntity<ApiResponse<AgendaCountersResponse>> obtenerContadores(
            @RequestParam(required = false) Integer companyId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaDesde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaHasta,
            @RequestParam(required = false) Long veterinarioId) {
        accesoValidator.validarLeer("VISTA_CITAS_AGENDA");
        AgendaCountersResponse resultado = citaService.obtenerContadores(
                companyId, fechaDesde, fechaHasta, veterinarioId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Contadores de agenda recuperados con éxito", resultado));
    }

    @GetMapping("/reminders/whatsapp")
    public ResponseEntity<ApiResponse<List<RecordatorioWhatsAppResponse>>> recordatoriosWhatsApp() {
        accesoValidator.validarLeer("VISTA_CITAS_AGENDA");
        Integer companyId = veterinaria.vargasvet.security.SecurityUtils.getCurrentCompanyId();
        return ResponseEntity.ok(new ApiResponse<>(true, "Recordatorios de citas recuperados",
                citaService.listarRecordatoriosWhatsApp(companyId)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<CitaResponse>> createCita(@Valid @RequestBody CitaRequest request) {
        accesoValidator.validarEscribir("VISTA_CITAS_AGENDA");
        CitaResponse response = citaService.createCita(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Cita programada exitosamente", response));
    }

    @PostMapping("/quick-booking")
    public ResponseEntity<ApiResponse<CitaResponse>> reservaRapida(@Valid @RequestBody veterinaria.vargasvet.dto.request.ReservaRapidaRequest request) {
        accesoValidator.validarEscribir("VISTA_CITAS_AGENDA");
        CitaResponse response = reservaRapidaService.reservar(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Horario reservado. Faltan los datos del paciente", response));
    }

    @PatchMapping("/{id}/link-patient")
    public ResponseEntity<ApiResponse<CitaResponse>> vincularPaciente(@PathVariable Long id,
            @Valid @RequestBody veterinaria.vargasvet.dto.request.VincularPacienteRequest request) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        CitaResponse response = citaService.vincularPaciente(id, request.getMascotaId());
        return ResponseEntity.ok(new ApiResponse<>(true, "Cita vinculada al paciente", response));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<CitaResponse>> actualizarCita(@PathVariable Long id, @Valid @RequestBody CitaRequest request) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        CitaResponse response = citaService.actualizarCita(id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Cita actualizada exitosamente", response));
    }

    @PutMapping("/{id}/reschedule")
    public ResponseEntity<ApiResponse<CitaResponse>> reprogramarCita(@PathVariable Long id, @Valid @RequestBody CitaRequest request) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        CitaResponse response = citaService.reprogramarCita(id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Cita reprogramada exitosamente", response));
    }

    @PatchMapping("/{id}/reschedule")
    public ResponseEntity<ApiResponse<CitaResponse>> patchReprogramarCita(@PathVariable Long id, @Valid @RequestBody CitaReprogramacionRequest request) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        CitaResponse response = citaService.reprogramarCita(id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Cita reprogramada exitosamente", response));
    }

    @PatchMapping("/{id}/reassign-veterinarian")
    public ResponseEntity<ApiResponse<CitaResponse>> reasignarVeterinario(@PathVariable Long id, @Valid @RequestBody CitaReasignacionVeterinarioRequest request) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        CitaResponse response = citaService.reasignarVeterinario(id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Veterinario reasignado exitosamente", response));
    }

    @PatchMapping("/{id}/start")
    public ResponseEntity<ApiResponse<Long>> iniciarAtencion(@PathVariable Long id) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        if (citaService.requiereConsultaClinica(id)) {
            accesoValidator.validarEscribir("VISTA_HISTORIAS");
        }
        Long consultaId = citaService.iniciarAtencion(id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Atención iniciada con éxito", consultaId));
    }

    @PatchMapping("/{id}/finish-service")
    public ResponseEntity<ApiResponse<CitaResponse>> finalizarServicio(
            @PathVariable Long id,
            @RequestBody(required = false) java.util.Map<String, String> body) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        String notas = body != null ? body.get("notas") : null;
        CitaResponse response = citaService.finalizarServicio(id, notas);
        return ResponseEntity.ok(new ApiResponse<>(true, "Servicio finalizado con éxito", response));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> eliminarCita(@PathVariable Long id) {
        accesoValidator.validarEliminar("VISTA_CITAS_AGENDA");
        citaService.eliminarCita(id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Cita eliminada con éxito", null));
    }

    @PatchMapping("/{id}/cancel")
    public ResponseEntity<ApiResponse<CitaResponse>> cancelarCita(@PathVariable Long id, @RequestParam(required = false) String motivo) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        String finalMotivo = (motivo == null || motivo.isBlank()) ? "Cancelado por el usuario" : motivo;
        CitaResponse cancelada = citaService.cancelarCita(id, finalMotivo);
        return ResponseEntity.ok(new ApiResponse<>(true, "Cita cancelada con éxito", cancelada));
    }

    @PatchMapping("/{id}/no-show")
    public ResponseEntity<ApiResponse<CitaResponse>> marcarNoAsistio(@PathVariable Long id) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        CitaResponse response = citaService.marcarNoAsistio(id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Cita marcada como inasistencia", response));
    }

    @PatchMapping("/{id}/check-in")
    public ResponseEntity<ApiResponse<CitaResponse>> marcarLlegada(@PathVariable Long id) {
        accesoValidator.validarModificar("VISTA_CITAS_AGENDA");
        CitaResponse response = citaService.marcarLlegada(id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Llegada registrada con éxito", response));
    }

    @GetMapping("/mascota/{mascotaId}/servicios")
    public ResponseEntity<ApiResponse<List<CitaResponse>>> getServiciosNoMedicos(@PathVariable Long mascotaId) {
        accesoValidator.validarLeer("VISTA_HISTORIAS");
        List<CitaResponse> result = citaService.getServiciosNoMedicos(mascotaId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Servicios recuperados con éxito", result));
    }
}
