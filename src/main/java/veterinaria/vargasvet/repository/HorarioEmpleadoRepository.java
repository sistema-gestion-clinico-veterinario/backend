package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.HorarioEmpleado;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Repository
public interface HorarioEmpleadoRepository extends JpaRepository<HorarioEmpleado, Long>, HorarioEmpleadoLoteRepository {
    List<HorarioEmpleado> findByEmpleadoId(Long empleadoId);
    
    List<HorarioEmpleado> findByEmpleadoIdAndFechaBetween(Long empleadoId, LocalDate start, LocalDate end);

    @Query("SELECT h FROM HorarioEmpleado h JOIN h.empleado e " +
           "WHERE e.company.id = :companyId AND e.estado = true AND h.fecha = :fecha " +
           "ORDER BY e.id, h.horaInicio")
    List<HorarioEmpleado> findDashboardSchedulesByCompanyAndDate(
            @Param("companyId") Integer companyId,
            @Param("fecha") LocalDate fecha);
    
    String SELECCION_DE_HORARIO = "SELECT new veterinaria.vargasvet.repository.HorarioDeEmpleado(" +
           "h.id, h.empleado.id, h.fecha, h.diaSemana, h.horaInicio, h.horaFin, h.activo) " +
           "FROM HorarioEmpleado h ";

    String ORDEN_CRONOLOGICO = "h.fecha ASC NULLS FIRST, h.horaInicio ASC";

    @Query(SELECCION_DE_HORARIO + "WHERE h.empleado.id = :empleadoId ORDER BY " + ORDEN_CRONOLOGICO)
    List<HorarioDeEmpleado> findHorarioDelEmpleado(@Param("empleadoId") Long empleadoId);

    @Query(SELECCION_DE_HORARIO + "WHERE h.empleado.id = :empleadoId AND h.activo = true ORDER BY " + ORDEN_CRONOLOGICO)
    List<HorarioDeEmpleado> findHorarioActivoDelEmpleado(@Param("empleadoId") Long empleadoId);

    @Query(SELECCION_DE_HORARIO + "WHERE h.empleado.company.id = :companyId ORDER BY h.empleado.id ASC, " + ORDEN_CRONOLOGICO)
    List<HorarioDeEmpleado> findHorariosDeLaEmpresa(@Param("companyId") Integer companyId);

    @Query(SELECCION_DE_HORARIO + "WHERE h.empleado.id = :empleadoId AND h.activo = true "
            + "AND (h.fecha IS NULL OR h.fecha >= :desde) ORDER BY " + ORDEN_CRONOLOGICO)
    List<HorarioDeEmpleado> findVigentesDelEmpleado(@Param("empleadoId") Long empleadoId, @Param("desde") LocalDate desde);

    @Query(SELECCION_DE_HORARIO + "WHERE h.empleado.company.id = :companyId AND h.activo = true "
            + "AND (h.fecha IS NULL OR h.fecha >= :desde) ORDER BY h.empleado.id ASC, " + ORDEN_CRONOLOGICO)
    List<HorarioDeEmpleado> findVigentesDeLaEmpresa(@Param("companyId") Integer companyId, @Param("desde") LocalDate desde);

    interface TurnoOcupado {
        LocalDate getFecha();
        LocalTime getHoraInicio();
        LocalTime getHoraFin();
    }

    @Query("SELECT h.fecha AS fecha, h.horaInicio AS horaInicio, h.horaFin AS horaFin FROM HorarioEmpleado h " +
           "WHERE h.empleado.id = :empleadoId AND h.fecha BETWEEN :start AND :end")
    List<TurnoOcupado> findTurnosOcupados(@Param("empleadoId") Long empleadoId,
                                          @Param("start") LocalDate start, @Param("end") LocalDate end);

    @Query("SELECT h FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId AND h.fecha = :fecha")
    List<HorarioEmpleado> findByEmpleadoIdAndFecha(@Param("empleadoId") Long empleadoId, @Param("fecha") LocalDate fecha);
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId")
    void deleteByEmpleadoId(@Param("empleadoId") Long empleadoId);
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId AND h.fecha BETWEEN :start AND :end")
    void deleteByEmpleadoIdAndFechaBetween(@Param("empleadoId") Long empleadoId, @Param("start") LocalDate start, @Param("end") LocalDate end);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId AND h.fecha = :fecha")
    void deleteByEmpleadoIdAndFecha(@Param("empleadoId") Long empleadoId, @Param("fecha") LocalDate fecha);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId AND h.fecha = :fecha AND h.horaInicio = :horaInicio")
    void deleteByEmpleadoIdAndFechaAndHoraInicio(@Param("empleadoId") Long empleadoId, @Param("fecha") LocalDate fecha, @Param("horaInicio") LocalTime horaInicio);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId AND h.fecha = :fecha AND (:inicio < h.horaFin AND :fin > h.horaInicio)")
    void deleteOverlapping(@Param("empleadoId") Long empleadoId, 
                           @Param("fecha") LocalDate fecha, 
                           @Param("inicio") LocalTime inicio, 
                           @Param("fin") LocalTime fin);

    @Query("SELECT COUNT(h) > 0 FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId " +
           "AND h.fecha = :fecha AND ((:inicio < h.horaFin AND :fin > h.horaInicio))")
    boolean existsOverlap(@Param("empleadoId") Long empleadoId, 
                          @Param("fecha") LocalDate fecha, 
                          @Param("inicio") LocalTime inicio, 
                          @Param("fin") LocalTime fin);

    @Query("SELECT COUNT(h) > 0 FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId " +
           "AND h.fecha = :fecha AND ((:inicio < h.horaFin AND :fin > h.horaInicio)) " +
           "AND h.id <> :excludeId")
    boolean existsOverlapExcluding(@Param("empleadoId") Long empleadoId, 
                                   @Param("fecha") LocalDate fecha, 
                                   @Param("inicio") LocalTime inicio, 
                                   @Param("fin") LocalTime fin,
                                   @Param("excludeId") Long excludeId);

    @Query("SELECT h FROM HorarioEmpleado h WHERE h.empleado.id = :empleadoId AND h.fecha = CAST(:fecha AS date)")
    List<HorarioEmpleado> findByEmpleadoIdAndFechaString(@Param("empleadoId") Long empleadoId, @Param("fecha") String fecha);
}
