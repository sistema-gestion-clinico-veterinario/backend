package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.repository.UsuarioPorRolRepository;
import veterinaria.vargasvet.util.AppClock;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class NotificadorAccesoAnomalo {

    static final String PLANTILLA = "email/alerta-acceso-anomalo-template";
    private static final String SIN_IDENTIFICAR = "No identificada";
    private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final UsuarioPorRolRepository usuarioPorRolRepository;
    private final EmailService emailService;

    public int avisarAlAdministradorDeLaPlataforma(Usuario afectado, String titulo, String detalle) {
        Set<String> correos = new LinkedHashSet<>();
        for (Usuario admin : usuarioPorRolRepository.findUsersWithActiveRolePurposeInAnyCompany(RolePurpose.PLATFORM_ADMIN)) {
            if (admin.isActivo() && admin.isEmailVerified() && admin.getEmail() != null) {
                correos.add(admin.getEmail());
            }
        }
        String clinica = afectado != null && afectado.getCompany() != null
                ? afectado.getCompany().getName() : SIN_IDENTIFICAR;
        String persona = afectado != null ? nombreCompleto(afectado) : SIN_IDENTIFICAR;
        for (String correo : correos) {
            Map<String, Object> modelo = new HashMap<>();
            modelo.put("companyName", clinica);
            modelo.put("titulo", titulo);
            modelo.put("detalle", detalle);
            modelo.put("persona", persona);
            modelo.put("fecha", AppClock.now().format(FORMATO_FECHA));
            emailService.sendEmail(emailService.createMail(correo, "Alerta de seguridad: " + titulo, modelo), PLANTILLA);
        }
        return correos.size();
    }

    private static String nombreCompleto(Usuario usuario) {
        return ((usuario.getNombre() == null ? "" : usuario.getNombre()) + " "
                + (usuario.getApellido() == null ? "" : usuario.getApellido())).trim();
    }
}
