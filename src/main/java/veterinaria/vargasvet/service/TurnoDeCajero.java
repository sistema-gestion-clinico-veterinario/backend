package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.repository.HorarioDeEmpleado;
import veterinaria.vargasvet.repository.HorarioEmpleadoRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

@Component
@RequiredArgsConstructor
public class TurnoDeCajero {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM");
    private static final String[] DIAS = {"Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom"};

    private final HorarioEmpleadoRepository horarioEmpleadoRepository;

    public record Tramo(LocalTime inicio, LocalTime fin) {
        public String texto() {
            return inicio.format(HORA) + "–" + fin.format(HORA);
        }
    }

    public record Estado(boolean tieneHorario, boolean dentro, List<Tramo> hoy, String resumen) {
        public String tramosDeHoy() {
            return hoy.isEmpty() ? "sin turno hoy"
                    : String.join(" y ", hoy.stream().map(Tramo::texto).toList());
        }
    }

    public Estado de(Long empleadoId, LocalDateTime ahora) {
        List<HorarioDeEmpleado> filas = horarioEmpleadoRepository.findVigentesDelEmpleado(empleadoId, ahora.toLocalDate());
        return estado(filas, ahora);
    }

    public Estado estado(List<HorarioDeEmpleado> filas, LocalDateTime ahora) {
        List<Tramo> hoy = tramosDelDia(filas, ahora.toLocalDate());
        LocalTime hora = ahora.toLocalTime();
        boolean dentro = hoy.stream().anyMatch(t -> !hora.isBefore(t.inicio()) && hora.isBefore(t.fin()));
        return new Estado(!filas.isEmpty(), dentro, hoy, resumen(filas));
    }

    public Map<Long, List<HorarioDeEmpleado>> vigentesDeLaEmpresa(Integer companyId, LocalDate desde) {
        Map<Long, List<HorarioDeEmpleado>> porEmpleado = new LinkedHashMap<>();
        horarioEmpleadoRepository.findVigentesDeLaEmpresa(companyId, desde)
                .forEach(fila -> porEmpleado.computeIfAbsent(fila.empleadoId(), id -> new ArrayList<>()).add(fila));
        return porEmpleado;
    }

    List<Tramo> tramosDelDia(List<HorarioDeEmpleado> filas, LocalDate dia) {
        List<HorarioDeEmpleado> delDia = filas.stream().filter(f -> dia.equals(f.fecha())).toList();
        DiaSemana semana = DiaSemana.desde(dia.getDayOfWeek());
        List<HorarioDeEmpleado> aplicables = !delDia.isEmpty() ? delDia
                : filas.stream().filter(f -> f.fecha() == null && semana == f.diaSemana()).toList();
        return aplicables.stream().map(f -> new Tramo(f.horaInicio(), f.horaFin()))
                .sorted(java.util.Comparator.comparing(Tramo::inicio)).toList();
    }

    String resumen(List<HorarioDeEmpleado> filas) {
        Map<String, TreeSet<Integer>> diasPorTramo = new LinkedHashMap<>();
        filas.stream().filter(f -> f.fecha() == null && f.diaSemana() != null)
                .sorted(java.util.Comparator.comparing(HorarioDeEmpleado::horaInicio))
                .forEach(f -> diasPorTramo.computeIfAbsent(new Tramo(f.horaInicio(), f.horaFin()).texto(),
                        t -> new TreeSet<>()).add(f.diaSemana().ordinal()));
        if (diasPorTramo.isEmpty()) {
            return filas.stream().filter(f -> f.fecha() != null).findFirst()
                    .map(f -> "Próx. " + f.fecha().format(DIA) + " " + new Tramo(f.horaInicio(), f.horaFin()).texto())
                    .orElse(null);
        }
        List<String> partes = new ArrayList<>();
        diasPorTramo.forEach((tramo, dias) -> partes.add(rangos(dias) + " " + tramo));
        return String.join(" · ", partes);
    }

    private static String rangos(TreeSet<Integer> dias) {
        List<String> trozos = new ArrayList<>();
        Integer inicio = null;
        Integer previo = null;
        for (Integer dia : dias) {
            if (inicio == null) {
                inicio = dia;
            } else if (dia != previo + 1) {
                trozos.add(trozo(inicio, previo));
                inicio = dia;
            }
            previo = dia;
        }
        trozos.add(trozo(inicio, previo));
        return String.join(", ", trozos);
    }

    private static String trozo(int inicio, int fin) {
        return inicio == fin ? DIAS[inicio] : DIAS[inicio] + (fin == inicio + 1 ? ", " : "–") + DIAS[fin];
    }
}
