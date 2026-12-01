package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Ventana;
import veterinaria.vargasvet.dto.request.VentanaRequest;
import veterinaria.vargasvet.dto.response.VentanaResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.VentanaRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class VentanaService {

    private static final String MODULO_AUDITORIA = "Catálogo de vistas";

    private final VentanaRepository ventanaRepository;
    private final AuditLogService auditLogService;

    @Transactional(readOnly = true)
    public List<VentanaResponse> listarTodas() {
        return ventanaRepository.findByActivoTrueOrderByOrdenAsc().stream().map(VentanaResponse::de).toList();
    }

    @Transactional(readOnly = true)
    public VentanaResponse obtenerPorId(Integer id) {
        return ventanaRepository.findById(id).map(VentanaResponse::de)
                .orElseThrow(() -> new ResourceNotFoundException("Ventana no encontrada"));
    }

    @Transactional
    public VentanaResponse crear(VentanaRequest datos) {
        Ventana ventana = new Ventana();
        ventana.setCodigo(normalizarCodigo(datos.codigo()));
        ventana.setNombre(datos.nombre());
        ventana.setGrupo(normalizarTexto(datos.grupo()));
        ventana.setOrden(datos.ordenOCero());
        ventana.setActivo(datos.activoPorDefecto());
        ventana.setIcono(datos.icono());
        ventana.setPresentacionDefault(datos.presentacionOAgrupada());
        if (ventanaRepository.findByCodigo(ventana.getCodigo()) != null) {
            throw new IllegalArgumentException("Ya existe una ventana con el código: " + ventana.getCodigo());
        }
        Ventana guardada = ventanaRepository.save(ventana);
        auditLogService.log("REGISTRAR_MODULO", MODULO_AUDITORIA,
                "Se registró el módulo " + guardada.getCodigo() + " \"" + guardada.getNombre() + "\"");
        return VentanaResponse.de(guardada);
    }

    @Transactional
    public VentanaResponse actualizar(Integer id, VentanaRequest datos) {
        Ventana ventana = ventanaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ventana no encontrada"));

        String nombreAnterior = ventana.getNombre();
        Integer ordenAnterior = ventana.getOrden();
        boolean activaAnterior = ventana.isActivo();

        ventana.setNombre(datos.nombre());
        ventana.setGrupo(normalizarTexto(datos.grupo()));
        ventana.setOrden(datos.ordenOCero());
        ventana.setActivo(datos.activoPorDefecto());

        Ventana guardada = ventanaRepository.save(ventana);
        List<String> cambios = new ArrayList<>();
        if (!Objects.equals(nombreAnterior, guardada.getNombre())) {
            cambios.add("nombre \"" + nombreAnterior + "\" → \"" + guardada.getNombre() + "\"");
        }
        if (!Objects.equals(ordenAnterior, guardada.getOrden())) {
            cambios.add("posición " + ordenAnterior + " → " + guardada.getOrden());
        }
        if (activaAnterior != guardada.isActivo()) {
            cambios.add(guardada.isActivo() ? "reactivado" : "retirado");
        }
        if (!cambios.isEmpty()) {
            auditLogService.log("MODIFICAR_MODULO", MODULO_AUDITORIA,
                    "Se modificó el módulo " + guardada.getCodigo() + ": " + String.join("; ", cambios));
        }
        return VentanaResponse.de(guardada);
    }

    @Transactional
    public void eliminar(Integer id) {
        Ventana ventana = ventanaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ventana no encontrada"));
        boolean estabaActivo = ventana.isActivo();
        ventana.setActivo(false);
        ventanaRepository.save(ventana);
        if (estabaActivo) {
            auditLogService.log("RETIRAR_MODULO", MODULO_AUDITORIA,
                    "Se retiró el módulo " + ventana.getCodigo() + " \"" + ventana.getNombre() + "\"");
        }
    }
    private String normalizarCodigo(String value) {
        return value == null ? null : value.trim().toUpperCase().replaceAll("\\s+", "_");
    }

    private String normalizarTexto(String value) {
        return value == null ? null : value.trim();
    }
}
