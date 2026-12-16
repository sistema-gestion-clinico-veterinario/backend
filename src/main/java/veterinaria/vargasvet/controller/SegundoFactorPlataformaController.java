package veterinaria.vargasvet.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import veterinaria.vargasvet.dto.ApiResponse;
import veterinaria.vargasvet.dto.request.ConfirmarSegundoFactorRequest;
import veterinaria.vargasvet.dto.request.IniciarSegundoFactorRequest;
import veterinaria.vargasvet.dto.request.SolicitudEnlaceSegundoFactorRequest;
import veterinaria.vargasvet.dto.response.ActivacionSegundoFactorResponse;
import veterinaria.vargasvet.dto.response.InicioSegundoFactorResponse;
import veterinaria.vargasvet.service.SegundoFactorPlataformaService;

@RestController
@RequestMapping("/auth/admin-login/segundo-factor")
@RequiredArgsConstructor
public class SegundoFactorPlataformaController {

    private final SegundoFactorPlataformaService segundoFactorService;

    @PostMapping("/solicitar")
    public ResponseEntity<ApiResponse<Void>> solicitar(@Valid @RequestBody SolicitudEnlaceSegundoFactorRequest request) {
        segundoFactorService.solicitarEnlace(request.getUsername());
        return ResponseEntity.ok(new ApiResponse<>(true,
                "Si la cuenta corresponde, te enviamos un enlace al correo registrado", null));
    }

    @PostMapping("/iniciar")
    public ResponseEntity<ApiResponse<InicioSegundoFactorResponse>> iniciar(
            @Valid @RequestBody IniciarSegundoFactorRequest request) {
        SegundoFactorPlataformaService.InicioDeEnrolamiento inicio =
                segundoFactorService.iniciar(request.getToken(), request.getPassword());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new ApiResponse<>(true, "Escanea el código con tu aplicación autenticadora",
                        new InicioSegundoFactorResponse(inicio.secreto(), inicio.uri())));
    }

    @PostMapping("/confirmar")
    public ResponseEntity<ApiResponse<ActivacionSegundoFactorResponse>> confirmar(
            @Valid @RequestBody ConfirmarSegundoFactorRequest request) {
        java.util.List<String> codigos = segundoFactorService.confirmar(
                request.getToken(), request.getPassword(), request.getCodigo());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new ApiResponse<>(true, "Segundo factor activado",
                        new ActivacionSegundoFactorResponse(codigos)));
    }
}
