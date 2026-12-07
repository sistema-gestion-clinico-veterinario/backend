package veterinaria.vargasvet.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.dto.response.AlertaDescargaMasivaResponse;
import veterinaria.vargasvet.dto.response.ResumenAlertasDescargaResponse;
import veterinaria.vargasvet.service.DescargasMasivasService;

@RestController
@RequestMapping("/admin/seguridad/descargas-masivas")
@RequiredArgsConstructor
@PreAuthorize("@accesoValidator.hasPurpose('COMPANY_ADMIN')")
public class AlertasDescargaMasivaController {
    private final DescargasMasivasService service;

    @GetMapping
    public ResponseEntity<ApiResponse<ResumenAlertasDescargaResponse>> listar(
            @RequestParam(defaultValue = "false") boolean soloPendientes) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Alertas de descargas masivas", service.listar(soloPendientes)));
    }

    @PostMapping("/{id}/revisada")
    public ResponseEntity<ApiResponse<AlertaDescargaMasivaResponse>> marcarRevisada(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>(true, "Alerta marcada como revisada", service.marcarRevisada(id)));
    }
}
