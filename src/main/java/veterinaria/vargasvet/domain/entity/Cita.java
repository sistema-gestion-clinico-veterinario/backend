package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import veterinaria.vargasvet.domain.enums.EstadoCita;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
@Entity
@Table(name = "citas", indexes = {
        @Index(name = "idx_citas_mascota_fecha", columnList = "mascota_id,fecha_hora_inicio"),
        @Index(name = "idx_citas_empleado_fecha", columnList = "empleado_id,fecha_hora_inicio"),
        @Index(name = "idx_citas_fecha_estado", columnList = "fecha_hora_inicio,estado")
})
public class Cita {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "numero_cita", unique = true, length = 24)
    private String numeroCita;

    @Column(name = "business_trace_id", nullable = false, unique = true, length = 50)
    private String businessTraceId;

    @Version
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "mascota_id", nullable = false)
    private Mascota mascota;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "empleado_id", nullable = true)
    private Empleado empleado;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "servicio_id", nullable = true)
    private ServiciosVeterinarios servicio;

    @Column(name = "motivo_cita", nullable = false)
    private String motivoCita;

    @Column(name = "fecha_hora_inicio", nullable = false)
    private LocalDateTime fechaHoraInicio;

    @Column(name = "fecha_hora_fin", nullable = false)
    private LocalDateTime fechaHoraFin;

    @Column(name = "duracion_minutos", nullable = false)
    private Integer duracionMinutos;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private EstadoCita estado = EstadoCita.PROGRAMADA;

    @Column(name = "notas", columnDefinition = "TEXT")
    private String notas;

    @Column(name = "motivo_cancelacion")
    private String motivoCancelacion;

    @Column(name = "motivo_reprogramacion")
    private String motivoReprogramacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reprogramado_por_user_id")
    private Usuario reprogramadoPor;

    @Column(name = "reprogramado_at")
    private LocalDateTime reprogramadoAt;

    @Column(name = "total_servicio", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalServicio;

    @Column(name = "monto_pagado", nullable = false, precision = 10, scale = 2)
    private BigDecimal montoPagado = BigDecimal.ZERO;

    @Column(name = "es_emergencia")
    private Boolean esEmergencia = false;

    @Column(name = "fuera_de_horario", nullable = false, columnDefinition = "boolean default false")
    private Boolean fueraDeHorario = false;

    @Column(name = "reserva_nombre_mascota", length = 80)
    private String reservaNombreMascota;

    @Column(name = "reserva_nombre_contacto", length = 120)
    private String reservaNombreContacto;

    @Column(name = "reserva_telefono", length = 20)
    private String reservaTelefono;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "creado_por_user_id")
    private Usuario creadoPor;

    @Column(name = "eliminada", nullable = false, columnDefinition = "boolean default false")
    private Boolean eliminada = false;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "eliminado_por_user_id")
    private Usuario eliminadoPor;

    @Column(name = "eliminado_at")
    private LocalDateTime eliminadoAt;

    @OneToMany(mappedBy = "cita", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private List<Purchase> pagos = new ArrayList<>();

    @OneToOne(mappedBy = "cita", fetch = FetchType.LAZY)
    private Consulta consulta;

    @OneToMany(mappedBy = "citaSuspende", fetch = FetchType.LAZY)
    private List<ControlPreventivo> controlesPreventivos = new ArrayList<>();

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        if (numeroCita == null || numeroCita.isBlank()) {
            numeroCita = veterinaria.vargasvet.util.NumeroDeCita.generar(veterinaria.vargasvet.util.AppClock.now().toLocalDate());
        }
        if (businessTraceId == null || businessTraceId.isBlank()) {
            businessTraceId = "ATT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24).toUpperCase();
        }
        createdAt = veterinaria.vargasvet.util.AppClock.now();
        updatedAt = veterinaria.vargasvet.util.AppClock.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = veterinaria.vargasvet.util.AppClock.now();
    }

    public boolean estaPagadaCompleta() {
        return montoPagado != null && totalServicio != null
                && montoPagado.compareTo(totalServicio) >= 0;
    }
}
