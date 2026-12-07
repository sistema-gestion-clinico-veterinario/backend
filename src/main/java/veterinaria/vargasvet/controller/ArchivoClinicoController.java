package veterinaria.vargasvet.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import veterinaria.vargasvet.domain.enums.TipoArchivo;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.dto.response.ArchivoClinicoResponse;
import veterinaria.vargasvet.security.AccesoValidator;
import veterinaria.vargasvet.service.ArchivoClinicoService;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.DescargasMasivasService;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/consultations/{consultationId}/files")
@RequiredArgsConstructor
public class ArchivoClinicoController {

    private final ArchivoClinicoService archivoClinicoService;
    private final AccesoValidator accesoValidator;
    private final AuditLogService auditLogService;
    private final DescargasMasivasService descargasMasivas;
    private final veterinaria.vargasvet.service.StorageService storageService;

    @PostMapping(consumes = "multipart/form-data")
    @PreAuthorize("@accesoValidator.can('VISTA_HISTORIAS', 'ESCRIBIR')")
    public ResponseEntity<ApiResponse<ArchivoClinicoResponse>> subirArchivo(
            @PathVariable("consultationId") Long consultaId,
            @RequestParam("file") MultipartFile file,
            @RequestParam("tipo") TipoArchivo tipo,
            @RequestParam(value = "descripcion", required = false) String descripcion,
            @RequestParam(value = "fechaDocumento", required = false)
            @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
            LocalDate fechaDocumento) {

        accesoValidator.validarEscribir("VISTA_HISTORIAS");
        ArchivoClinicoResponse response = archivoClinicoService.subirArchivo(consultaId, file, tipo, descripcion, fechaDocumento);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Archivo cargado exitosamente", response));
    }

    @GetMapping
    @PreAuthorize("@accesoValidator.can('VISTA_HISTORIAS', 'LEER')")
    public ResponseEntity<ApiResponse<List<ArchivoClinicoResponse>>> listarArchivos(@PathVariable("consultationId") Long consultaId) {
        accesoValidator.validarLeer("VISTA_HISTORIAS");
        List<ArchivoClinicoResponse> archivos = archivoClinicoService.listarPorConsulta(consultaId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Archivos recuperados con éxito", archivos));
    }

    @GetMapping("/{id}/content")
    @PreAuthorize("@accesoValidator.can('VISTA_HISTORIAS', 'LEER')")
    public ResponseEntity<?> servirContenido(
            @PathVariable("consultationId") Long consultaId,
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean descargar) {
        accesoValidator.validarLeer("VISTA_HISTORIAS");
        ArchivoClinicoResponse meta = archivoClinicoService.obtenerPorId(id);
        if (descargar) {
            registrarDescarga(id);
        }
        String contentType = meta.getTipoMime() != null ? meta.getTipoMime() : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        String disposition = descargar
                ? "attachment; filename=\"" + meta.getNombre() + "\""
                : "inline; filename=\"" + meta.getNombre() + "\"";

        if (meta.getUrl() != null && meta.getUrl().startsWith("http")) {
            // Redirigir a una URL firmada de corta duracion en vez de descargar el
            // archivo entero al backend y reenviarlo: evita el doble salto de red
            // (backend<->Supabase, backend<->navegador) que hacia lenta la apertura
            // de archivos, sin dejar el bucket publicamente accesible sin permiso
            // (el permiso ya se valido arriba, antes de emitir el enlace firmado).
            String signedUrl = storageService.createSignedUrl(meta.getUrl(), 60,
                    descargar ? meta.getNombre() : null);
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(java.net.URI.create(signedUrl))
                    .build();
        }

        Resource resource = archivoClinicoService.servirContenido(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .contentType(MediaType.parseMediaType(contentType))
                .body(resource);
    }

    private void registrarDescarga(Long archivoId) {
        auditLogService.log(DescargasMasivasService.ACCION_DESCARGAR_ARCHIVO_CLINICO, "Historias Clínicas",
                "El usuario descargó el archivo clínico " + archivoId + ".");
        descargasMasivas.vigilar();
    }

    @GetMapping("/{id}/content-url")
    @PreAuthorize("@accesoValidator.can('VISTA_HISTORIAS', 'LEER')")
    public ResponseEntity<ApiResponse<Map<String, String>>> urlDelContenido(
            @PathVariable("consultationId") Long consultaId,
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean descargar) {
        accesoValidator.validarLeer("VISTA_HISTORIAS");
        ArchivoClinicoResponse meta = archivoClinicoService.obtenerPorId(id);
        Map<String, String> data = new HashMap<>();
        if (descargar) {
            registrarDescarga(id);
        }
        if (meta.getUrl() != null && meta.getUrl().startsWith("http")) {
            data.put("url", storageService.createSignedUrl(meta.getUrl(), 30, descargar ? meta.getNombre() : null));
        }
        return ResponseEntity.ok(new ApiResponse<>(true, "Enlace temporal del archivo", data));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@accesoValidator.can('VISTA_HISTORIAS', 'ELIMINAR')")
    public ResponseEntity<ApiResponse<Void>> eliminar(
            @PathVariable("consultationId") Long consultaId,
            @PathVariable Long id) {
        accesoValidator.validarEliminar("VISTA_HISTORIAS");
        archivoClinicoService.eliminar(id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Archivo eliminado exitosamente", null));
    }
}
