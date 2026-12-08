package veterinaria.vargasvet.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Cita;
import veterinaria.vargasvet.domain.entity.Purchase;
import veterinaria.vargasvet.domain.enums.EstadoCita;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.PaymentStatus;
import veterinaria.vargasvet.domain.enums.TipoPurchase;
import veterinaria.vargasvet.domain.enums.ReceiptStatus;
import veterinaria.vargasvet.dto.request.PagoRequest;
import veterinaria.vargasvet.dto.request.ReferenciaPago;
import veterinaria.vargasvet.dto.request.ReceiptResultRequest;
import veterinaria.vargasvet.dto.response.PagoResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CitaRepository;
import veterinaria.vargasvet.repository.PurchaseRepository;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.CajaService;
import veterinaria.vargasvet.service.PagoService;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import veterinaria.vargasvet.dto.response.PagoListResponse;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.SecurityUtils;

import java.math.BigDecimal;
import java.util.stream.Collectors;
import java.util.function.Function;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PagoServiceImpl implements PagoService {

    private final CitaRepository citaRepository;
    private final PurchaseRepository purchaseRepository;
    private final UsuarioRepository usuarioRepository;
    private final AuditLogService auditLogService;
    private final CajaService cajaService;
    private final veterinaria.vargasvet.service.PetOwnershipService petOwnershipService;

    @Override
    @Transactional
    public PagoResponse registrar(PagoRequest request, String idempotencyKey) {
        Cita cita = findAccessibleCita(request.getCitaId(), true);
        Integer companyId = getCitaCompanyId(cita);
        String normalizedKey = normalizeIdempotencyKey(idempotencyKey);
        if (normalizedKey != null) {
            Purchase existing = purchaseRepository.findByCompanyIdAndIdempotencyKey(companyId, normalizedKey)
                    .orElse(null);
            if (existing != null) {
                if (existing.getCita() == null || !existing.getCita().getId().equals(cita.getId())) {
                    throw new IllegalArgumentException("La clave de operación ya fue utilizada para otro pago");
                }
                return toResponse(existing, calculateChange(existing));
            }
        }

        if (cita.getEstado() == EstadoCita.CANCELADA || cita.getEstado() == EstadoCita.NO_ASISTIO) {
            throw new IllegalArgumentException("No se puede registrar un pago para una cita con estado: " + cita.getEstado());
        }

        if (cita.getEstado() != EstadoCita.COMPLETADA) {
            petOwnershipService.assertOperable(cita.getMascota());
        }

        BigDecimal total = cita.getTotalServicio() != null ? cita.getTotalServicio() : BigDecimal.ZERO;
        BigDecimal pagadoActual = cita.getMontoPagado() != null ? cita.getMontoPagado() : BigDecimal.ZERO;
        BigDecimal saldo = total.subtract(pagadoActual);
        if (saldo.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("La cuenta de la cita ya se encuentra pagada");
        }

        BigDecimal montoAplicado = request.getMonto() != null ? request.getMonto() : saldo;
        if (montoAplicado.compareTo(BigDecimal.ZERO) <= 0 || montoAplicado.compareTo(saldo) > 0) {
            throw new IllegalArgumentException("El monto debe ser mayor a cero y no superar el saldo pendiente de S/ " + saldo);
        }

        BigDecimal montoRecibido = null;
        BigDecimal cambio = null;
        PaymentStatus estado = montoAplicado.compareTo(saldo) == 0 ? PaymentStatus.PAID : PaymentStatus.PENDING;
        String mercadoPagoId = null;
        String mpStatus = null;

        if (request.getMetodoPago() == MetodoPago.EFECTIVO) {
            if (request.getMontoRecibido() == null) {
                throw new IllegalArgumentException("El monto recibido es obligatorio para pagos en efectivo");
            }
            montoRecibido = request.getMontoRecibido();
            if (montoRecibido.compareTo(montoAplicado) < 0) {
                throw new IllegalArgumentException("El monto recibido no cubre el importe a aplicar");
            }
            if (montoRecibido.compareTo(new BigDecimal("10000.00")) > 0) {
                throw new IllegalArgumentException("El monto recibido no puede superar S/ 10,000.00");
            }
            cambio = montoRecibido.subtract(montoAplicado);
            if (cambio.compareTo(new BigDecimal("1000.00")) > 0) {
                throw new IllegalArgumentException("El vuelto no puede superar S/ 1,000.00; verifique el monto recibido");
            }
        }

        Purchase pago = new Purchase();
        pago.setCita(cita);
        ReferenciaPago referencia = request.referencia();
        pago.setMetodoPago(request.getMetodoPago());
        pago.setReferenciaOperacion(referencia.operacion());
        pago.setUltimosDigitos(referencia.ultimosDigitos());
        pago.setTotal(montoAplicado);
        pago.setMontoRecibido(montoRecibido);
        pago.setPaymentStatus(estado);
        pago.setTipoPurchase(TipoPurchase.SERVICIO_CITA);
        pago.setMercadoPagoId(mercadoPagoId);
        pago.setMpStatus(mpStatus);
        pago.setCreatedAt(veterinaria.vargasvet.util.AppClock.now());
        pago.setCompany(cita.getMascota().getApoderado().getCompany());
        usuarioRepository.findById(SecurityUtils.getCurrentUserId()).ifPresent(pago::setUser);
        pago.setIdempotencyKey(normalizedKey);
        pago.setBusinessTraceId(cita.getBusinessTraceId());
        pago.setReceiptStatus(ReceiptStatus.PENDING);
        pago.setReceiptAttempts(0);

        Purchase savedPago = purchaseRepository.save(pago);

        cita.setMontoPagado(pagadoActual.add(montoAplicado));
        citaRepository.save(cita);

        auditLogService.logBusiness(companyId, "REGISTRAR_PAGO", "Facturación",
                "Se registró el pago " + savedPago.getId() + " por S/ " + montoAplicado
                        + " para la cita " + cita.getNumeroCita() + " mediante " + request.getMetodoPago(),
                cita.getBusinessTraceId(), "PAGO", savedPago.getId().toString(),
                "PENDIENTE", estado.name());

        cajaService.registrarIngresoPorCita(cita, companyId, montoAplicado, request.getMetodoPago(), savedPago.getId(), referencia);

        return toResponse(savedPago, cambio);
    }

    @Override
    @Transactional
    public PagoResponse reportarComprobante(Long pagoId, ReceiptResultRequest request) {
        Integer companyId = SecurityUtils.getCurrentCompanyId();
        Purchase pago = SecurityUtils.isSuperAdmin()
                ? purchaseRepository.findById(pagoId).orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado"))
                : purchaseRepository.findByIdAndCompanyId(pagoId, companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado"));

        ReceiptStatus previous = pago.getReceiptStatus();
        pago.setReceiptAttempts((pago.getReceiptAttempts() == null ? 0 : pago.getReceiptAttempts()) + 1);
        if (Boolean.TRUE.equals(request.getGenerated())) {
            pago.setReceiptStatus(ReceiptStatus.GENERATED);
            pago.setReceiptGeneratedAt(veterinaria.vargasvet.util.AppClock.now());
            pago.setReceiptError(null);
        } else {
            // El pago permanece confirmado. El comprobante queda pendiente para reintento.
            pago.setReceiptStatus(ReceiptStatus.PENDING);
            pago.setReceiptError(request.getError() == null || request.getError().isBlank()
                    ? "No se pudo generar el comprobante"
                    : request.getError().trim());
        }
        Purchase saved = purchaseRepository.save(pago);
        auditLogService.logBusiness(saved.getCompany() != null ? saved.getCompany().getId() : companyId,
                Boolean.TRUE.equals(request.getGenerated()) ? "GENERAR_COMPROBANTE" : "COMPROBANTE_PENDIENTE",
                "Facturación",
                Boolean.TRUE.equals(request.getGenerated())
                        ? "Se generó el comprobante del pago " + saved.getId()
                        : "El comprobante del pago " + saved.getId() + " quedó pendiente de reintento",
                saved.getBusinessTraceId(), "COMPROBANTE", saved.getId().toString(),
                previous != null ? previous.name() : null, saved.getReceiptStatus().name());
        return toResponse(saved, calculateChange(saved));
    }

    @Override
    @Transactional(readOnly = true)
    public PagoResponse obtenerPorCita(Long citaId) {
        findAccessibleCita(citaId, false);
        Purchase pago = purchaseRepository
                .findTopByCitaIdAndTipoPurchaseOrderByCreatedAtDesc(citaId, TipoPurchase.SERVICIO_CITA)
                .orElseThrow(() -> new ResourceNotFoundException("No se encontró un pago para la cita con ID: " + citaId));

        BigDecimal cambio = null;
        if (pago.getMontoRecibido() != null && pago.getTotal() != null
                && pago.getMontoRecibido().compareTo(pago.getTotal()) > 0) {
            cambio = pago.getMontoRecibido().subtract(pago.getTotal());
        }
        return toResponse(pago, cambio);
    }

    @Override
    @Transactional(readOnly = true)
    public PagoResponse obtenerPorId(Long pagoId) {
        Purchase pago = (SecurityUtils.isSuperAdmin()
                ? purchaseRepository.findById(pagoId)
                : purchaseRepository.findByIdAndCompanyId(pagoId, SecurityUtils.getCurrentCompanyId()))
                .filter(p -> p.getTipoPurchase() == TipoPurchase.SERVICIO_CITA)
                .orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado"));
        return toResponse(pago, calculateChange(pago));
    }

    @Override
    @Transactional
    public Page<PagoListResponse> listarTodos(int page, int size, Integer companyId) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Integer resolvedCompanyId = resolverCompanyId(companyId);

        return purchaseRepository.findByCompanyId(resolvedCompanyId, TipoPurchase.SERVICIO_CITA, pageable)
                .map(this::toListResponse);
    }

    @Override
    @Transactional
    public Page<PagoListResponse> listarHistorialPorEmpresa(int page, int size, Integer companyId,
                                                              Integer clienteId, Long mascotaId,
                                                              java.time.LocalDate fechaDesde, java.time.LocalDate fechaHasta,
                                                              PaymentStatus estado, MetodoPago metodoPago) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Integer resolvedCompanyId = resolverCompanyId(companyId);

        java.time.LocalDateTime desde = fechaDesde != null ? fechaDesde.atStartOfDay() : null;
        java.time.LocalDateTime hasta = fechaHasta != null ? fechaHasta.atTime(23, 59, 59) : null;

        Page<Long> ids = purchaseRepository.buscarIdsDelHistorial(
                resolvedCompanyId, TipoPurchase.SERVICIO_CITA,
                clienteId, mascotaId, desde, hasta, estado, metodoPago, pageable);
        Map<Long, PurchaseRepository.PagoDelHistorial> pagos = ids.isEmpty() ? Map.of()
                : purchaseRepository.listadoDelHistorial(ids.getContent()).stream()
                        .collect(Collectors.toMap(PurchaseRepository.PagoDelHistorial::getId, Function.identity()));
        return ids.map(id -> aListadoDelHistorial(pagos.get(id)));
    }

    @Override
    @Transactional
    public java.util.List<PagoListResponse> ultimosDelHistorial(int cantidad, Integer companyId) {
        Integer resolvedCompanyId = resolverCompanyId(companyId);
        java.util.List<Long> ids = purchaseRepository.ultimosIdsDelHistorial(
                resolvedCompanyId, TipoPurchase.SERVICIO_CITA, PageRequest.of(0, cantidad));
        if (ids.isEmpty()) {
            return java.util.List.of();
        }
        Map<Long, PurchaseRepository.PagoDelHistorial> pagos = purchaseRepository.listadoDelHistorial(ids).stream()
                .collect(Collectors.toMap(PurchaseRepository.PagoDelHistorial::getId, Function.identity()));
        return ids.stream().map(id -> aListadoDelHistorial(pagos.get(id))).toList();
    }

    private PagoListResponse aListadoDelHistorial(PurchaseRepository.PagoDelHistorial p) {
        PagoListResponse r = new PagoListResponse();
        r.setId(p.getId());
        r.setMetodoPago(p.getMetodoPago());
        r.setReferenciaOperacion(p.getReferenciaOperacion());
        r.setUltimosDigitos(p.getUltimosDigitos());
        r.setMonto(p.getTotal());
        r.setMontoRecibido(p.getMontoRecibido());
        r.setFechaPago(p.getCreatedAt());
        r.setEstado(p.getPaymentStatus());
        r.setReceiptStatus(p.getReceiptStatus());

        BigDecimal cambio = null;
        if (p.getMontoRecibido() != null && p.getTotal() != null
                && p.getMontoRecibido().compareTo(p.getTotal()) > 0) {
            cambio = p.getMontoRecibido().subtract(p.getTotal());
        }
        r.setCambio(cambio);

        if (p.getCitaId() != null) {
            r.setCitaId(p.getCitaId());
            String numeroCita = p.getNumeroCita();
            if (numeroCita == null || numeroCita.isBlank()) {
                numeroCita = citaRepository.findById(p.getCitaId()).map(this::asegurarNumeroCita).orElse(null);
            }
            r.setNumeroCita(numeroCita);
            r.setEstadoCita(p.getEstadoCita() != null ? p.getEstadoCita().name() : null);
            r.setMascotaNombre(p.getMascotaNombre());
            if (p.getClienteUsuarioId() != null) {
                r.setClienteNombre(nombreCompleto(p.getClienteNombre(), p.getClienteApellido()));
            }
            r.setServicioNombre(p.getServicioNombre());
            if (p.getVeterinarioUsuarioId() != null) {
                r.setVeterinarioNombre(nombreCompleto(p.getVeterinarioNombre(), p.getVeterinarioApellido()));
            }
        } else if (p.getUsuarioId() != null) {
            r.setClienteNombre(nombreCompleto(p.getUsuarioNombre(), p.getUsuarioApellido()));
        }
        return r;
    }

    private String nombreCompleto(String nombre, String apellido) {
        return (nombre != null ? nombre : "") + " " + (apellido != null ? apellido : "");
    }

    private Integer resolverCompanyId(Integer companyIdParam) {
        if (SecurityUtils.isSuperAdmin()) {
            if (companyIdParam == null) {
                throw new IllegalArgumentException("El parámetro companyId es requerido para SUPER_ADMIN");
            }
            return companyIdParam;
        }
        return SecurityUtils.getCurrentCompanyId();
    }

    private PagoListResponse toListResponseFromCita(Cita cita) {
        PagoListResponse r = new PagoListResponse();
        r.setCitaId(cita.getId());
        r.setNumeroCita(asegurarNumeroCita(cita));
        r.setId(cita.getId());

        Purchase purchase = null;
        if (cita.getPagos() != null && !cita.getPagos().isEmpty()) {
            purchase = cita.getPagos().get(0);
        }

        if (purchase != null) {
            r.setMetodoPago(purchase.getMetodoPago());
            r.setMonto(purchase.getTotal());
            r.setMontoRecibido(purchase.getMontoRecibido());
            r.setFechaPago(purchase.getCreatedAt());
            r.setEstado(purchase.getPaymentStatus());

            BigDecimal cambio = null;
            if (purchase.getMontoRecibido() != null && purchase.getTotal() != null
                    && purchase.getMontoRecibido().compareTo(purchase.getTotal()) > 0) {
                cambio = purchase.getMontoRecibido().subtract(purchase.getTotal());
            }
            r.setCambio(cambio);
        } else {
            r.setMonto(cita.getTotalServicio());
            r.setEstado(computePaymentStatus(cita));
        }

        r.setEstadoCita(cita.getEstado() != null ? cita.getEstado().name() : null);

        if (cita.getMascota() != null) {
            r.setMascotaNombre(cita.getMascota().getNombreCompleto());
            if (cita.getMascota().getApoderado() != null
                    && cita.getMascota().getApoderado().getUser() != null) {
                var apUser = cita.getMascota().getApoderado().getUser();
                r.setClienteNombre(
                        (apUser.getNombre() != null ? apUser.getNombre() : "")
                        + " " + (apUser.getApellido() != null ? apUser.getApellido() : "")
                );
            }
        }
        if (cita.getServicio() != null) {
            r.setServicioNombre(cita.getServicio().getNombre());
        }
        if (cita.getEmpleado() != null && cita.getEmpleado().getUser() != null) {
            var vetUser = cita.getEmpleado().getUser();
            r.setVeterinarioNombre(
                    (vetUser.getNombre() != null ? vetUser.getNombre() : "")
                    + " " + (vetUser.getApellido() != null ? vetUser.getApellido() : "")
            );
        }
        return r;
    }

    private PaymentStatus computePaymentStatus(Cita cita) {
        BigDecimal total = cita.getTotalServicio();
        BigDecimal pagado = cita.getMontoPagado();
        if (total != null && pagado != null && pagado.compareTo(total) >= 0) {
            return PaymentStatus.PAID;
        }
        return PaymentStatus.PENDING;
    }

    @Override
    @Transactional
    public Page<PagoListResponse> listarMisPagos(int page, int size) {
        Integer usuarioId = SecurityUtils.getCurrentUserId();
        veterinaria.vargasvet.domain.entity.Usuario user = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        PageRequest pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Integer companyId = SecurityUtils.getCurrentCompanyId();
        if (companyId == null) {
            return Page.empty(pageable);
        }
        return purchaseRepository.findByApoderadoUserIdAndCompanyId(user.getId(), companyId, TipoPurchase.SERVICIO_CITA, pageable)
                .map(this::toListResponse);
    }

    private PagoListResponse toListResponse(Purchase p) {
        PagoListResponse r = new PagoListResponse();
        r.setId(p.getId());
        r.setMetodoPago(p.getMetodoPago());
        r.setReferenciaOperacion(p.getReferenciaOperacion());
        r.setUltimosDigitos(p.getUltimosDigitos());
        r.setMonto(p.getTotal());
        r.setMontoRecibido(p.getMontoRecibido());
        r.setFechaPago(p.getCreatedAt());
        r.setEstado(p.getPaymentStatus());
        r.setReceiptStatus(p.getReceiptStatus());

        BigDecimal cambio = null;
        if (p.getMontoRecibido() != null && p.getTotal() != null
                && p.getMontoRecibido().compareTo(p.getTotal()) > 0) {
            cambio = p.getMontoRecibido().subtract(p.getTotal());
        }
        r.setCambio(cambio);

        if (p.getCita() != null) {
            r.setCitaId(p.getCita().getId());
            r.setNumeroCita(asegurarNumeroCita(p.getCita()));
            r.setEstadoCita(p.getCita().getEstado() != null ? p.getCita().getEstado().name() : null);
            if (p.getCita().getMascota() != null) {
                r.setMascotaNombre(p.getCita().getMascota().getNombreCompleto());
                if (p.getCita().getMascota().getApoderado() != null
                        && p.getCita().getMascota().getApoderado().getUser() != null) {
                    veterinaria.vargasvet.domain.entity.Usuario apUser = p.getCita().getMascota().getApoderado().getUser();
                    r.setClienteNombre(
                            (apUser.getNombre() != null ? apUser.getNombre() : "")
                            + " " + (apUser.getApellido() != null ? apUser.getApellido() : "")
                    );
                }
            }
            if (p.getCita().getServicio() != null) {
                r.setServicioNombre(p.getCita().getServicio().getNombre());
            }
            if (p.getCita().getEmpleado() != null && p.getCita().getEmpleado().getUser() != null) {
                veterinaria.vargasvet.domain.entity.Usuario vetUser = p.getCita().getEmpleado().getUser();
                r.setVeterinarioNombre(
                        (vetUser.getNombre() != null ? vetUser.getNombre() : "")
                        + " " + (vetUser.getApellido() != null ? vetUser.getApellido() : "")
                );
            }
        } else if (p.getUser() != null) {
            // Fallback for non-cita purchases (e.g., virtual store, future item types)
            r.setClienteNombre(
                    (p.getUser().getNombre() != null ? p.getUser().getNombre() : "")
                    + " " + (p.getUser().getApellido() != null ? p.getUser().getApellido() : "")
            );
        }
        return r;
    }

    private Integer getCitaCompanyId(Cita cita) {
        try {
            if (cita.getMascota() != null && cita.getMascota().getApoderado() != null
                    && cita.getMascota().getApoderado().getCompany() != null) {
                return cita.getMascota().getApoderado().getCompany().getId();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private String normalizeIdempotencyKey(String key) {
        if (key == null || key.isBlank()) return null;
        String normalized = key.trim();
        if (normalized.length() > 100 || !normalized.matches("[A-Za-z0-9._:-]+")) {
            throw new IllegalArgumentException("La clave de idempotencia no es válida");
        }
        return normalized;
    }

    private BigDecimal calculateChange(Purchase pago) {
        if (pago.getMontoRecibido() != null && pago.getTotal() != null
                && pago.getMontoRecibido().compareTo(pago.getTotal()) > 0) {
            return pago.getMontoRecibido().subtract(pago.getTotal());
        }
        return null;
    }

    private Cita findAccessibleCita(Long citaId, boolean forUpdate) {
        if (SecurityUtils.isSuperAdmin()) {
            return (forUpdate ? citaRepository.findByIdForUpdate(citaId) : citaRepository.findById(citaId))
                    .orElseThrow(() -> citaNotFound(citaId));
        }

        Integer companyId = SecurityUtils.getCurrentCompanyId();
        if (companyId == null) {
            throw new AccessDeniedException("El usuario no tiene una empresa asignada");
        }

        return (forUpdate
                ? citaRepository.findByIdAndCompanyIdForUpdate(citaId, companyId)
                : citaRepository.findByIdAndCompanyId(citaId, companyId))
                .orElseThrow(() -> citaNotFound(citaId));
    }

    private ResourceNotFoundException citaNotFound(Long citaId) {
        return new ResourceNotFoundException("Cita no encontrada con ID: " + citaId);
    }

    private String asegurarNumeroCita(Cita cita) {
        if (cita.getNumeroCita() == null || cita.getNumeroCita().isBlank()) {
            java.time.LocalDate fecha = cita.getFechaHoraInicio() != null
                    ? cita.getFechaHoraInicio().toLocalDate()
                    : java.time.LocalDate.now();
            cita.setNumeroCita(veterinaria.vargasvet.util.NumeroDeCita.generar(fecha));
            citaRepository.save(cita);
        }
        return cita.getNumeroCita();
    }

    private PagoResponse toResponse(Purchase pago, BigDecimal cambio) {
        PagoResponse response = new PagoResponse();
        response.setId(pago.getId());
        response.setCitaId(pago.getCita().getId());
        response.setNumeroCita(asegurarNumeroCita(pago.getCita()));
        response.setMetodoPago(pago.getMetodoPago());
        response.setReferenciaOperacion(pago.getReferenciaOperacion());
        response.setUltimosDigitos(pago.getUltimosDigitos());
        response.setMonto(pago.getTotal());
        response.setMontoRecibido(pago.getMontoRecibido());
        response.setCambio(cambio);
        BigDecimal totalCuenta = pago.getCita().getTotalServicio() != null ? pago.getCita().getTotalServicio() : BigDecimal.ZERO;
        BigDecimal totalPagado = pago.getCita().getMontoPagado() != null ? pago.getCita().getMontoPagado() : BigDecimal.ZERO;
        response.setSaldoPendiente(totalCuenta.subtract(totalPagado).max(BigDecimal.ZERO));
        response.setFechaPago(pago.getCreatedAt());
        response.setEstado(pago.getPaymentStatus());
        response.setMercadoPagoId(pago.getMercadoPagoId());
        response.setMpStatus(pago.getMpStatus());
        response.setBusinessTraceId(pago.getBusinessTraceId());
        response.setReceiptStatus(pago.getReceiptStatus());
        response.setReceiptAttempts(pago.getReceiptAttempts());
        response.setReceiptError(pago.getReceiptError());
        return response;
    }
}
