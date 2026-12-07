package veterinaria.vargasvet.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import veterinaria.vargasvet.domain.enums.AudienciaAvisoPrivacidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

@DataJpaTest
@Import(ConsentimientoDatosService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ConsentimientoSinAvisoNoDejaTransaccionRotaTest {

    @Autowired private ConsentimientoDatosService service;
    @Autowired private PlatformTransactionManager transactionManager;

    @MockitoBean private CompanyComplianceService complianceService;
    @MockitoBean private AuditLogService auditLogService;
    @MockitoBean private CompanyMembershipService membershipService;
    @MockitoBean private AvisoPrivacidadEntregaService entregaService;

    @Test
    void quienCapturaLaFaltaDeAvisoPuedeConfirmarSuTransaccionSinErrorInterno() {
        when(complianceService.gestionadoPorSoftvet(anyInt(), any())).thenReturn(true);
        TransactionTemplate transaccion = new TransactionTemplate(transactionManager);
        boolean[] capturada = {false};

        assertThatCode(() -> transaccion.executeWithoutResult(estado -> {
            try {
                service.exigirAltaValida(999, AudienciaAvisoPrivacidad.TRABAJADORES_Y_USUARIOS, true);
            } catch (IllegalStateException sinAviso) {
                capturada[0] = true;
            }
        })).doesNotThrowAnyException();

        assertThat(capturada[0]).isTrue();
    }
}
