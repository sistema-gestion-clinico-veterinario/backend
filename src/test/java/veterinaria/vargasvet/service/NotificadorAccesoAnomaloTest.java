package veterinaria.vargasvet.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.dto.Mail;
import veterinaria.vargasvet.repository.UsuarioPorRolRepository;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificadorAccesoAnomaloTest {

    private UsuarioPorRolRepository roles;
    private EmailService correo;
    private NotificadorAccesoAnomalo notificador;
    private Usuario afectado;

    @BeforeEach
    void preparar() {
        roles = mock(UsuarioPorRolRepository.class);
        correo = mock(EmailService.class);
        when(correo.createMail(anyString(), anyString(), any())).thenAnswer(i -> {
            Mail mail = new Mail();
            mail.setTo(i.getArgument(0));
            mail.setSubject(i.getArgument(1));
            mail.setModel(i.getArgument(2));
            return mail;
        });
        notificador = new NotificadorAccesoAnomalo(roles, correo);

        Company clinica = new Company();
        clinica.setId(7);
        clinica.setName("Clínica Patitas");
        afectado = persona(21, "ana@clinica.test", "Ana", "Pérez", true, true);
        afectado.setCompany(clinica);
    }

    private Usuario persona(int id, String email, String nombre, String apellido, boolean activo, boolean verificado) {
        Usuario u = new Usuario();
        u.setId(id);
        u.setEmail(email);
        u.setNombre(nombre);
        u.setApellido(apellido);
        u.setActivo(activo);
        u.setEmailVerified(verificado);
        return u;
    }

    private void administradoresDeLaPlataforma(Usuario... admins) {
        when(roles.findUsersWithActiveRolePurposeInAnyCompany(RolePurpose.PLATFORM_ADMIN)).thenReturn(List.of(admins));
    }

    @Test
    void avisaAlAdministradorDeLaPlataformaConLaClinicaLaPersonaYElDetalle() {
        administradoresDeLaPlataforma(persona(1, "plataforma@softvet.test", "Sofía", "Rojas", true, true));

        int enviados = notificador.avisarAlAdministradorDeLaPlataforma(afectado, "cuenta bloqueada", "Detalle del evento");

        assertThat(enviados).isEqualTo(1);
        ArgumentCaptor<Mail> correos = ArgumentCaptor.forClass(Mail.class);
        verify(correo).sendEmail(correos.capture(), eq("email/alerta-acceso-anomalo-template"));
        assertThat(correos.getValue().getTo()).isEqualTo("plataforma@softvet.test");
        assertThat(correos.getValue().getSubject()).startsWith("Alerta de seguridad");
        Map<String, Object> modelo = correos.getValue().getModel();
        assertThat(modelo).containsEntry("persona", "Ana Pérez").containsEntry("companyName", "Clínica Patitas")
                .containsEntry("detalle", "Detalle del evento").containsEntry("titulo", "cuenta bloqueada");
    }

    @Test
    void nuncaConsultaNiAvisaALosAdministradoresDeLaClinica() {
        administradoresDeLaPlataforma(persona(1, "plataforma@softvet.test", "Sofía", "Rojas", true, true));

        notificador.avisarAlAdministradorDeLaPlataforma(afectado, "t", "d");

        verify(roles, never()).findUsersWithActiveRolePurpose(any(), any());
    }

    @Test
    void avisaATodosLosAdministradoresDeLaPlataformaActivosYConCorreoVerificado() {
        administradoresDeLaPlataforma(
                persona(1, "uno@softvet.test", "A", "A", true, true),
                persona(2, "dos@softvet.test", "B", "B", true, true),
                persona(3, "inactivo@softvet.test", "C", "C", false, true),
                persona(4, "sinverificar@softvet.test", "D", "D", true, false));

        int enviados = notificador.avisarAlAdministradorDeLaPlataforma(afectado, "t", "d");

        assertThat(enviados).isEqualTo(2);
        ArgumentCaptor<Mail> correos = ArgumentCaptor.forClass(Mail.class);
        verify(correo, times(2)).sendEmail(correos.capture(), anyString());
        assertThat(correos.getAllValues()).extracting(Mail::getTo)
                .containsExactlyInAnyOrder("uno@softvet.test", "dos@softvet.test");
    }

    @Test
    void noRepiteElCorreoSiLaMismaDireccionApareceDosVeces() {
        administradoresDeLaPlataforma(persona(1, "admin@softvet.test", "A", "A", true, true),
                persona(2, "admin@softvet.test", "A", "A", true, true));

        assertThat(notificador.avisarAlAdministradorDeLaPlataforma(afectado, "t", "d")).isEqualTo(1);
    }

    @Test
    void sinPersonaOSinClinicaIdentificadaIgualAvisaIndicandoQueNoSeIdentifico() {
        administradoresDeLaPlataforma(persona(1, "plataforma@softvet.test", "Sofía", "Rojas", true, true));

        notificador.avisarAlAdministradorDeLaPlataforma(null, "t", "d");

        ArgumentCaptor<Mail> correos = ArgumentCaptor.forClass(Mail.class);
        verify(correo).sendEmail(correos.capture(), anyString());
        assertThat(correos.getValue().getModel()).containsEntry("persona", "No identificada")
                .containsEntry("companyName", "No identificada");
    }

    @Test
    void sinAdministradoresDeLaPlataformaNoEnviaNada() {
        administradoresDeLaPlataforma();

        assertThat(notificador.avisarAlAdministradorDeLaPlataforma(afectado, "t", "d")).isZero();

        verify(correo, never()).sendEmail(any(), anyString());
    }
}
