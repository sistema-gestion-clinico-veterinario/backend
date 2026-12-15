package veterinaria.vargasvet.service.horarios;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.CompanyOperatingHour;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.dto.request.CompanyOperatingHourDTO;
import veterinaria.vargasvet.dto.response.HorariosAfectadosResponse;
import veterinaria.vargasvet.dto.response.HorariosAfectadosResponse.EmpleadoAfectado;
import veterinaria.vargasvet.dto.response.HorariosAfectadosResponse.TurnoAfectado;
import veterinaria.vargasvet.repository.CompanyOperatingHourRepository;
import veterinaria.vargasvet.repository.EmpleadoDelInforme;
import veterinaria.vargasvet.repository.EmpleadoRepository;
import veterinaria.vargasvet.repository.HorarioDeEmpleado;
import veterinaria.vargasvet.repository.HorarioEmpleadoRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.util.AppClock;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static veterinaria.vargasvet.dto.response.HorariosAfectadosResponse.CLINICA_CERRADA;
import static veterinaria.vargasvet.dto.response.HorariosAfectadosResponse.FUERA_DE_HORARIO;

@Component
@RequiredArgsConstructor
public class ImpactoDelHorarioDeLaEmpresa {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final CompanyOperatingHourRepository horariosDeLaEmpresa;
    private final EmpleadoRepository empleadoRepository;
    private final HorarioEmpleadoRepository horarioEmpleadoRepository;

    private record HorarioDelDia(boolean abre, LocalTime apertura, LocalTime cierre) {
    }

    private record Grupo(DiaSemana dia, LocalTime inicio, LocalTime fin, String motivo, boolean semanal) {
    }

    @Transactional(readOnly = true)
    public HorariosAfectadosResponse calcular(Integer companyId, List<CompanyOperatingHourDTO> propuestos) {
        validarAcceso(companyId);
        Map<DiaSemana, HorarioDelDia> nuevos = horariosResultantes(companyId, propuestos);
        List<EmpleadoDelInforme> activos = empleadoRepository.findEmpleadosActivosDelInforme(companyId);
        if (nuevos.isEmpty() || activos.isEmpty()) {
            return new HorariosAfectadosResponse(0, 0, List.of());
        }
        Map<Long, EmpleadoDelInforme> porId = activos.stream()
                .collect(Collectors.toMap(EmpleadoDelInforme::empleadoId, Function.identity(), (a, b) -> a, LinkedHashMap::new));

        Map<Long, List<HorarioDeEmpleado>> turnosPorEmpleado = new LinkedHashMap<>();
        horarioEmpleadoRepository.findVigentesDeLaEmpresa(companyId, AppClock.today()).stream()
                .filter(fila -> porId.containsKey(fila.empleadoId()))
                .forEach(fila -> turnosPorEmpleado.computeIfAbsent(fila.empleadoId(), id -> new ArrayList<>()).add(fila));

        List<EmpleadoAfectado> afectados = new ArrayList<>();
        int totalTurnos = 0;
        for (EmpleadoDelInforme empleado : activos) {
            List<TurnoAfectado> turnos = turnosAfectados(turnosPorEmpleado.getOrDefault(empleado.empleadoId(), List.of()), nuevos);
            if (!turnos.isEmpty()) {
                afectados.add(new EmpleadoAfectado(empleado.empleadoId(), empleado.nombreCompleto(), empleado.cargo(), turnos));
                totalTurnos += turnos.stream().mapToInt(t -> t.semanal() ? 1 : t.fechas()).sum();
            }
        }
        return new HorariosAfectadosResponse(afectados.size(), totalTurnos, afectados);
    }

    private List<TurnoAfectado> turnosAfectados(List<HorarioDeEmpleado> filas, Map<DiaSemana, HorarioDelDia> nuevos) {
        Map<Grupo, List<LocalDate>> fechasPorGrupo = new LinkedHashMap<>();
        for (HorarioDeEmpleado fila : filas) {
            DiaSemana dia = fila.fecha() != null ? DiaSemana.desde(fila.fecha().getDayOfWeek()) : fila.diaSemana();
            HorarioDelDia horario = dia == null ? null : nuevos.get(dia);
            if (horario == null) {
                continue;
            }
            String motivo = motivo(horario, fila.horaInicio(), fila.horaFin());
            if (motivo == null) {
                continue;
            }
            Grupo grupo = new Grupo(dia, fila.horaInicio(), fila.horaFin(), motivo, fila.fecha() == null);
            List<LocalDate> fechas = fechasPorGrupo.computeIfAbsent(grupo, g -> new ArrayList<>());
            if (fila.fecha() != null) {
                fechas.add(fila.fecha());
            }
        }
        return fechasPorGrupo.entrySet().stream()
                .map(e -> aTurno(e.getKey(), e.getValue()))
                .sorted(Comparator.comparing(TurnoAfectado::diaSemana).thenComparing(TurnoAfectado::horaInicio))
                .toList();
    }

    private static TurnoAfectado aTurno(Grupo grupo, List<LocalDate> fechas) {
        LocalDate desde = fechas.stream().min(Comparator.naturalOrder()).orElse(null);
        LocalDate hasta = fechas.stream().max(Comparator.naturalOrder()).orElse(null);
        return new TurnoAfectado(grupo.dia(), grupo.inicio().format(HORA), grupo.fin().format(HORA), grupo.motivo(),
                grupo.semanal(), fechas.size(), desde, hasta);
    }

    private static String motivo(HorarioDelDia horario, LocalTime inicio, LocalTime fin) {
        if (!horario.abre()) {
            return CLINICA_CERRADA;
        }
        return inicio.isBefore(horario.apertura()) || fin.isAfter(horario.cierre()) ? FUERA_DE_HORARIO : null;
    }

    private Map<DiaSemana, HorarioDelDia> horariosResultantes(Integer companyId, List<CompanyOperatingHourDTO> propuestos) {
        Map<DiaSemana, HorarioDelDia> resultado = new EnumMap<>(DiaSemana.class);
        for (CompanyOperatingHour actual : horariosDeLaEmpresa.findByCompanyId(companyId)) {
            resultado.put(actual.getDiaSemana(), new HorarioDelDia(
                    !Boolean.FALSE.equals(actual.getIsOpen()), actual.getOpeningTime(), actual.getClosingTime()));
        }
        if (propuestos != null) {
            for (CompanyOperatingHourDTO propuesto : propuestos) {
                if (propuesto.getDiaSemana() == null) {
                    continue;
                }
                boolean abre = !Boolean.FALSE.equals(propuesto.getIsOpen());
                resultado.put(propuesto.getDiaSemana(),
                        new HorarioDelDia(abre, propuesto.getOpeningTime(), propuesto.getClosingTime()));
            }
        }
        resultado.values().removeIf(h -> h.abre() && (h.apertura() == null || h.cierre() == null));
        return resultado;
    }

    private void validarAcceso(Integer companyId) {
        if (SecurityUtils.isSuperAdmin()) {
            return;
        }
        Integer actual = SecurityUtils.getCurrentCompanyId();
        if (actual == null || !actual.equals(companyId)) {
            throw new AccessDeniedException("No tiene permiso para acceder a otra empresa");
        }
    }
}
