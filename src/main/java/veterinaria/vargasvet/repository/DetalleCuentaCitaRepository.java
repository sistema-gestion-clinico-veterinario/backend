package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import veterinaria.vargasvet.domain.entity.DetalleCuentaCita;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

public interface DetalleCuentaCitaRepository extends JpaRepository<DetalleCuentaCita, Long> {
    List<DetalleCuentaCita> findByCitaIdOrderByCreatedAtAscIdAsc(Long citaId);
    boolean existsByCitaIdAndEsServicioBaseTrue(Long citaId);

    @Query("""
            SELECT d
            FROM DetalleCuentaCita d
            WHERE d.cita.id IN :citaIds
            ORDER BY d.createdAt ASC, d.id ASC
            """)
    List<DetalleCuentaCita> findDeLasCitas(@Param("citaIds") Collection<Long> citaIds);
    interface ProductoDeCuenta {
        Long getProductoId();
        String getNombre();
        Long getCantidad();
        BigDecimal getMonto();
    }

    @Query("SELECT pr.id AS productoId, pr.nombre AS nombre, SUM(d.cantidad) AS cantidad, " +
           "COALESCE(SUM(d.subtotal), 0) AS monto " +
           "FROM DetalleCuentaCita d JOIN d.producto pr WHERE d.cita.id IN :citaIds " +
           "AND d.tipo <> veterinaria.vargasvet.domain.enums.TipoDetalleCuenta.DESCUENTO " +
           "GROUP BY pr.id, pr.nombre")
    List<ProductoDeCuenta> productosDeLasCuentas(@Param("citaIds") Collection<Long> citaIds);
}
