package veterinaria.vargasvet.service;

import org.springframework.data.domain.Page;
import veterinaria.vargasvet.dto.request.VentaLibreRequest;
import veterinaria.vargasvet.dto.response.VentaLibreResponse;

public interface VentaLibreService {
    VentaLibreResponse registrar(VentaLibreRequest request);

    VentaLibreResponse obtenerPorId(Long id);

    Page<VentaLibreResponse> listar(Integer companyId, java.time.LocalDate desde, java.time.LocalDate hasta, int page, int size);
}
