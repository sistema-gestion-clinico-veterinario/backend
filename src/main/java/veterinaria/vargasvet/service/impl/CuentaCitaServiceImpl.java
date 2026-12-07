package veterinaria.vargasvet.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Cita;
import veterinaria.vargasvet.domain.entity.DetalleCuentaCita;
import veterinaria.vargasvet.domain.entity.Mascota;
import veterinaria.vargasvet.domain.entity.Producto;
import veterinaria.vargasvet.domain.enums.EspecieMascota;
import veterinaria.vargasvet.domain.enums.TipoAplicacionProducto;
import veterinaria.vargasvet.domain.enums.TipoDetalleCuenta;
import veterinaria.vargasvet.dto.request.DetalleCuentaRequest;
import veterinaria.vargasvet.dto.response.CuentaCitaResponse;
import veterinaria.vargasvet.dto.response.DetalleCuentaResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CitaRepository;
import veterinaria.vargasvet.repository.DetalleCuentaCitaRepository;
import veterinaria.vargasvet.repository.ProductoRepository;
import veterinaria.vargasvet.security.AccesoValidator;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.CuentaCitaService;
import veterinaria.vargasvet.service.InventarioStockService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CuentaCitaServiceImpl implements CuentaCitaService {

    private final CitaRepository citaRepository;
    private final DetalleCuentaCitaRepository detalleRepository;
    private final ProductoRepository productoRepository;
    private final AuditLogService auditLogService;
    private final AccesoValidator accesoValidator;
    private final InventarioStockService inventarioStockService;

    @Override
    @Transactional
    public Page<CuentaCitaResponse> listarPendientes(Integer companyId, int page, int size) {
        Integer resolvedCompanyId = resolverCompanyId(companyId);
        Page<Cita> pendientes = citaRepository.findCuentasPendientes(resolvedCompanyId, PageRequest.of(page, size));
        Map<Long, List<DetalleCuentaCita>> detallesPorCita = detallesDeLasCitas(pendientes.getContent());
        return pendientes.map(cita -> {
            asegurarNumeroCita(cita);
            return map(cita, detallesPorCita.getOrDefault(cita.getId(), List.of()));
        });
    }

    private Map<Long, List<DetalleCuentaCita>> detallesDeLasCitas(List<Cita> citas) {
        if (citas.isEmpty()) {
            return Map.of();
        }
        List<Long> citaIds = citas.stream().map(Cita::getId).toList();
        return detalleRepository.findDeLasCitas(citaIds).stream()
                .collect(Collectors.groupingBy(detalle -> detalle.getCita().getId()));
    }

    @Override
    @Transactional
    public CuentaCitaResponse obtener(Long citaId) {
        Cita cita = obtenerCitaAutorizada(citaId);
        asegurarNumeroCita(cita);
        asegurarServicioBase(cita);
        return map(cita, detalleRepository.findByCitaIdOrderByCreatedAtAscIdAsc(citaId));
    }

    @Override
    @Transactional
    public CuentaCitaResponse agregarDetalle(Long citaId, DetalleCuentaRequest request) {
        Cita cita = obtenerCitaAutorizada(citaId);
        validarEditable(cita);
        asegurarServicioBase(cita);

        BigDecimal precio = request.getPrecioUnitario().setScale(2, RoundingMode.HALF_UP);
        if (request.getTipo() == TipoDetalleCuenta.DESCUENTO) {
            if (precio.compareTo(BigDecimal.ZERO) >= 0) precio = precio.negate();
        } else if (precio.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Solo los descuentos pueden tener importe negativo");
        }
        if (precio.abs().compareTo(new BigDecimal("50000.00")) > 0) {
            throw new IllegalArgumentException("El precio unitario supera el máximo permitido");
        }

        Producto producto = request.getProductoId() == null ? null
                : obtenerProductoDeLaEmpresa(request.getProductoId(), getCompanyId(cita));
        if (producto != null) {
            DetalleCuentaCita existente = lineaDelMismoProducto(citaId, producto, request.getTipo(), precio);
            if (existente != null) {
                return sumarCantidad(cita, existente, request.getCantidad());
            }
            validarAplicacionPorEspecie(cita, producto, request.getJustificacionUsoExcepcional());
        }

        DetalleCuentaCita detalle = new DetalleCuentaCita();
        detalle.setCita(cita);
        detalle.setTipo(request.getTipo());
        detalle.setDescripcion(request.getDescripcion().trim());
        detalle.setCantidad(request.getCantidad());
        detalle.setPrecioUnitario(precio);
        detalle.setSubtotal(precio.multiply(BigDecimal.valueOf(request.getCantidad())).setScale(2, RoundingMode.HALF_UP));
        detalle.setEsServicioBase(false);
        detalle.setRegistradoPor(SecurityUtils.getCurrentUserEmail());
        detalle.setProducto(producto);

        detalle = detalleRepository.saveAndFlush(detalle);
        if (detalle.getProducto() != null) {
            inventarioStockService.descontar(detalle.getProducto(), detalle.getCantidad(),
                    "CUENTA_CITA_DETALLE", detalle.getId());
        }

        recalcularTotal(cita);
        return map(cita, detalleRepository.findByCitaIdOrderByCreatedAtAscIdAsc(citaId));
    }

    private DetalleCuentaCita lineaDelMismoProducto(Long citaId, Producto producto, TipoDetalleCuenta tipo, BigDecimal precio) {
        return detalleRepository.findByCitaIdOrderByCreatedAtAscIdAsc(citaId).stream()
                .filter(d -> !Boolean.TRUE.equals(d.getEsServicioBase()))
                .filter(d -> d.getProducto() != null && producto.getId().equals(d.getProducto().getId()))
                .filter(d -> d.getTipo() == tipo)
                .filter(d -> d.getPrecioUnitario().compareTo(precio) == 0)
                .findFirst()
                .orElse(null);
    }

    private CuentaCitaResponse sumarCantidad(Cita cita, DetalleCuentaCita existente, int adicional) {
        int nueva = existente.getCantidad() + adicional;
        if (nueva > MAX_CANTIDAD_POR_CONCEPTO) {
            throw new IllegalArgumentException("La cantidad máxima por concepto es " + MAX_CANTIDAD_POR_CONCEPTO);
        }
        inventarioStockService.descontar(existente.getProducto(), adicional, "CUENTA_CITA_DETALLE", existente.getId());
        existente.setCantidad(nueva);
        existente.setSubtotal(existente.getPrecioUnitario().multiply(BigDecimal.valueOf(nueva)).setScale(2, RoundingMode.HALF_UP));
        detalleRepository.save(existente);
        recalcularTotal(cita);
        return map(cita, detalleRepository.findByCitaIdOrderByCreatedAtAscIdAsc(cita.getId()));
    }

    private static final int MAX_CANTIDAD_POR_CONCEPTO = 999;

    private Producto obtenerProductoDeLaEmpresa(Long productoId, Integer companyId) {
        Producto producto = productoRepository.findById(productoId)
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado con ID: " + productoId));
        if (producto.getCompany() == null || !producto.getCompany().getId().equals(companyId)) {
            throw new IllegalArgumentException("El producto no pertenece a esta empresa");
        }
        return producto;
    }

    /**
     * Reglas de aplicación por especie cuando la venta queda vinculada a una mascota:
     * USO_GENERAL y productos aún sin clasificar (NO_ESPECIFICADO) se permiten siempre;
     * ESPECIES_ESPECIFICAS solo si la especie de la mascota está entre las autorizadas.
     * Fuera de eso, el producto queda bloqueado salvo que un veterinario autorizado registre
     * la justificación clínica, caso en el que se deja auditoría del uso excepcional.
     */
    private void validarAplicacionPorEspecie(Cita cita, Producto producto, String justificacion) {
        if (producto.getAplicacionEspecie() != TipoAplicacionProducto.ESPECIES_ESPECIFICAS) {
            return;
        }
        Mascota mascota = cita.getMascota();
        EspecieMascota especieMascota = mascota != null ? mascota.getEspecie() : null;
        if (especieMascota == null || producto.getEspecies().contains(especieMascota)) {
            return;
        }

        String especies = describirEspecies(producto);
        if (justificacion == null || justificacion.isBlank()) {
            throw new IllegalArgumentException("El producto «" + producto.getNombre()
                    + "» está indicado para " + especies
                    + " y no corresponde a la especie de la mascota (" + especieMascota
                    + "). Un usuario con permiso para crear o editar productos puede autorizarlo indicando la justificación clínica");
        }
        if (!puedeAutorizarUsoExcepcional()) {
            throw new AccessDeniedException(
                    "No tienes permiso para autorizar el uso excepcional de este producto");
        }
        auditLogService.log(getCompanyId(cita), "USO_EXCEPCIONAL_ESPECIE", "Cuenta de cita",
                "Uso excepcional de «" + producto.getNombre() + "» (SKU " + producto.getSku()
                        + ") en " + mascota.getNombreCompleto() + " de especie " + especieMascota
                        + ". Producto indicado para " + especies
                        + ". Justificación clínica: " + justificacion.trim());
    }

    private boolean puedeAutorizarUsoExcepcional() {
        return accesoValidator.can("VISTA_PRODUCTOS", "ESCRIBIR")
                || accesoValidator.can("VISTA_PRODUCTOS", "MODIFICAR");
    }

    private String describirEspecies(Producto producto) {
        Set<EspecieMascota> especies = producto.getEspecies();
        if (especies == null || especies.isEmpty()) {
            return "sin especies registradas";
        }
        return especies.stream()
                .map(this::enPlural)
                .sorted()
                .collect(Collectors.joining(", "));
    }

    private String enPlural(EspecieMascota especie) {
        return ESPECIES_EN_PLURAL.getOrDefault(especie, especie.name().toLowerCase(Locale.ROOT));
    }

    private static final Map<EspecieMascota, String> ESPECIES_EN_PLURAL = Map.ofEntries(
            Map.entry(EspecieMascota.PERRO, "perros"),
            Map.entry(EspecieMascota.GATO, "gatos"),
            Map.entry(EspecieMascota.AVE, "aves"),
            Map.entry(EspecieMascota.REPTIL, "reptiles"),
            Map.entry(EspecieMascota.ROEDOR, "roedores"),
            Map.entry(EspecieMascota.EXOTICO, "exóticos"),
            Map.entry(EspecieMascota.OTRO, "otros"));

    @Override
    @Transactional
    public CuentaCitaResponse eliminarDetalle(Long citaId, Long detalleId) {
        Cita cita = obtenerCitaAutorizada(citaId);
        validarEditable(cita);
        DetalleCuentaCita detalle = detalleRepository.findById(detalleId)
                .filter(d -> d.getCita().getId().equals(citaId))
                .orElseThrow(() -> new ResourceNotFoundException("Concepto de cuenta no encontrado"));
        if (Boolean.TRUE.equals(detalle.getEsServicioBase())) {
            throw new IllegalArgumentException("El servicio principal de la cita no se puede eliminar");
        }
        if (detalle.getProducto() != null) {
            inventarioStockService.restaurar(detalle.getProducto(), detalle.getCantidad(),
                    "CUENTA_CITA_DETALLE", detalle.getId());
        }
        detalleRepository.delete(detalle);
        detalleRepository.flush();
        recalcularTotal(cita);
        return map(cita, detalleRepository.findByCitaIdOrderByCreatedAtAscIdAsc(citaId));
    }

    @Override
    @Transactional
    public CuentaCitaResponse actualizarDetalle(Long citaId, Long detalleId, DetalleCuentaRequest request) {
        Cita cita = obtenerCitaAutorizada(citaId);
        validarEditable(cita);
        DetalleCuentaCita detalle = detalleRepository.findById(detalleId)
                .filter(d -> d.getCita().getId().equals(citaId))
                .orElseThrow(() -> new ResourceNotFoundException("Concepto de cuenta no encontrado"));
        if (Boolean.TRUE.equals(detalle.getEsServicioBase())) {
            throw new IllegalArgumentException("El servicio principal se actualiza desde la cita");
        }

        BigDecimal precio = request.getPrecioUnitario().setScale(2, RoundingMode.HALF_UP);
        if (request.getTipo() == TipoDetalleCuenta.DESCUENTO) {
            if (precio.compareTo(BigDecimal.ZERO) >= 0) precio = precio.negate();
        } else if (precio.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Solo los descuentos pueden tener importe negativo");
        }

        if (detalle.getProducto() != null) {
            int delta = request.getCantidad() - detalle.getCantidad();
            if (delta > 0) {
                inventarioStockService.descontar(detalle.getProducto(), delta,
                        "CUENTA_CITA_DETALLE", detalle.getId());
            } else if (delta < 0) {
                inventarioStockService.restaurar(detalle.getProducto(), -delta,
                        "CUENTA_CITA_DETALLE", detalle.getId());
            }
        }

        detalle.setTipo(request.getTipo());
        detalle.setDescripcion(request.getDescripcion().trim());
        detalle.setCantidad(request.getCantidad());
        detalle.setPrecioUnitario(precio);
        detalle.setSubtotal(precio.multiply(BigDecimal.valueOf(request.getCantidad())).setScale(2, RoundingMode.HALF_UP));
        detalleRepository.save(detalle);
        recalcularTotal(cita);
        return map(cita, detalleRepository.findByCitaIdOrderByCreatedAtAscIdAsc(citaId));
    }

    private void asegurarServicioBase(Cita cita) {
        if (detalleRepository.existsByCitaIdAndEsServicioBaseTrue(cita.getId())) return;
        BigDecimal precio = cita.getTotalServicio() != null ? cita.getTotalServicio() : BigDecimal.ZERO;
        if (precio.compareTo(BigDecimal.ZERO) <= 0 && cita.getServicio() == null) return;

        DetalleCuentaCita detalle = new DetalleCuentaCita();
        detalle.setCita(cita);
        detalle.setTipo(TipoDetalleCuenta.SERVICIO);
        detalle.setDescripcion(cita.getServicio() != null ? cita.getServicio().getNombre() : "Servicio veterinario");
        detalle.setCantidad(1);
        detalle.setPrecioUnitario(precio.setScale(2, RoundingMode.HALF_UP));
        detalle.setSubtotal(precio.setScale(2, RoundingMode.HALF_UP));
        detalle.setEsServicioBase(true);
        detalle.setRegistradoPor("SISTEMA");
        detalleRepository.save(detalle);
    }

    private void recalcularTotal(Cita cita) {
        BigDecimal total = detalleRepository.findByCitaIdOrderByCreatedAtAscIdAsc(cita.getId()).stream()
                .map(DetalleCuentaCita::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal pagado = cita.getMontoPagado() != null ? cita.getMontoPagado() : BigDecimal.ZERO;
        if (total.compareTo(pagado) < 0) {
            throw new IllegalArgumentException("El total de la cuenta no puede ser menor al monto ya pagado");
        }
        cita.setTotalServicio(total);
        citaRepository.save(cita);
    }

    private void validarEditable(Cita cita) {
        switch (cita.getEstado()) {
            case CANCELADA, ELIMINADA, NO_ASISTIO ->
                    throw new IllegalArgumentException("No se puede modificar la cuenta de una cita " + cita.getEstado());
            default -> { }
        }
    }

    private Cita obtenerCitaAutorizada(Long citaId) {
        Cita cita = citaRepository.findById(citaId)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada: " + citaId));
        Integer citaCompanyId = getCompanyId(cita);
        Integer currentCompanyId = SecurityUtils.getCurrentCompanyId();
        if (!SecurityUtils.isSuperAdmin() && (currentCompanyId == null || !currentCompanyId.equals(citaCompanyId))) {
            throw new IllegalArgumentException("La cita no pertenece a la sede activa");
        }
        return cita;
    }

    private Integer resolverCompanyId(Integer companyId) {
        if (SecurityUtils.isSuperAdmin()) {
            if (companyId == null) throw new IllegalArgumentException("Debe seleccionar una sede");
            return companyId;
        }
        Integer current = SecurityUtils.getCurrentCompanyId();
        if (current == null) throw new IllegalArgumentException("No se pudo determinar la sede activa");
        return current;
    }

    private Integer getCompanyId(Cita cita) {
        return cita.getMascota().getApoderado().getCompany().getId();
    }

    private CuentaCitaResponse map(Cita cita, List<DetalleCuentaCita> detalles) {
        BigDecimal total = cita.getTotalServicio() != null ? cita.getTotalServicio() : BigDecimal.ZERO;
        BigDecimal pagado = cita.getMontoPagado() != null ? cita.getMontoPagado() : BigDecimal.ZERO;
        BigDecimal saldo = total.subtract(pagado).max(BigDecimal.ZERO);

        CuentaCitaResponse response = new CuentaCitaResponse();
        response.setCitaId(cita.getId());
        response.setNumeroCita(cita.getNumeroCita());
        response.setMascotaNombre(cita.getMascota().getNombreCompleto());
        response.setEspecie(cita.getMascota().getEspecie());
        String nombre = cita.getMascota().getApoderado().getUser().getNombre();
        String apellido = cita.getMascota().getApoderado().getUser().getApellido();
        response.setApoderadoNombre(((nombre != null ? nombre : "") + " " + (apellido != null ? apellido : "")).trim());
        response.setServicioNombre(cita.getServicio() != null ? cita.getServicio().getNombre() : cita.getMotivoCita());
        response.setFechaAtencion(cita.getFechaHoraInicio());
        response.setEstadoCita(cita.getEstado());
        response.setCompanyId(getCompanyId(cita));
        response.setTotal(total);
        response.setMontoPagado(pagado);
        response.setSaldoPendiente(saldo);
        response.setEstadoPago(pagado.signum() == 0 ? "PENDIENTE" : saldo.signum() == 0 ? "PAGADA" : "PAGO_PARCIAL");
        response.setDetalles(detalles.stream().map(this::mapDetalle).toList());
        return response;
    }

    private void asegurarNumeroCita(Cita cita) {
        if (cita.getNumeroCita() != null && !cita.getNumeroCita().isBlank()) return;
        cita.setNumeroCita(veterinaria.vargasvet.util.NumeroDeCita.generar(cita.getFechaHoraInicio().toLocalDate()));
        citaRepository.save(cita);
    }

    private DetalleCuentaResponse mapDetalle(DetalleCuentaCita detalle) {
        DetalleCuentaResponse response = new DetalleCuentaResponse();
        response.setId(detalle.getId());
        response.setTipo(detalle.getTipo());
        response.setDescripcion(detalle.getDescripcion());
        response.setCantidad(detalle.getCantidad());
        response.setPrecioUnitario(detalle.getPrecioUnitario());
        response.setSubtotal(detalle.getSubtotal());
        response.setEsServicioBase(detalle.getEsServicioBase());
        response.setProductoId(detalle.getProducto() != null ? detalle.getProducto().getId() : null);
        return response;
    }
}
