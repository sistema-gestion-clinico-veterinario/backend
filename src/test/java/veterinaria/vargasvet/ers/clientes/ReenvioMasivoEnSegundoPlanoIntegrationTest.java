package veterinaria.vargasvet.ers.clientes;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse;
import veterinaria.vargasvet.exception.MailDeliveryException;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.repository.ReenvioInvitacionesLoteRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.security.UsuarioPrincipal;
import veterinaria.vargasvet.service.ApoderadoService;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.EjecutorReenvioInvitaciones;
import veterinaria.vargasvet.service.LoteReenvioInvitacionesStore;
import veterinaria.vargasvet.service.ReenvioMasivoInvitacionesService;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({LoteReenvioInvitacionesStore.class, ReenvioMasivoEnSegundoPlanoIntegrationTest.Config.class})
class ReenvioMasivoEnSegundoPlanoIntegrationTest {

    @TestConfiguration
    static class Config {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }

    @Autowired private LoteReenvioInvitacionesStore store;
    @Autowired private ReenvioInvitacionesLoteRepository repository;
    @Autowired private CompanyRepository companyRepository;

    private final ApoderadoService apoderadoService = mock(ApoderadoService.class);
    private final EjecutorReenvioInvitaciones ejecutor = new EjecutorReenvioInvitaciones();
    private ReenvioMasivoInvitacionesService service;
    private Company company;

    @BeforeEach
    void setUp() {
        service = new ReenvioMasivoInvitacionesService(apoderadoService, mock(AuditLogService.class), store, ejecutor);
        Company nueva = new Company();
        nueva.setName("Clínica segundo plano");
        nueva.setSlug("clinica-segundo-plano");
        nueva.setActivo(true);
        company = companyRepository.saveAndFlush(nueva);
        UsuarioPrincipal principal = new UsuarioPrincipal(
                1, "admin@clinica.test", "", List.of(), company.getId(),
                2, RoleScope.STAFF, RolePurpose.COMPANY_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void limpiar() {
        ejecutor.detener();
        SecurityContextHolder.clearContext();
        repository.deleteAll();
        companyRepository.deleteAll();
    }

    private ReenvioMasivoInvitacionesResponse esperarFin(Long loteId) throws InterruptedException {
        long limite = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < limite) {
            ReenvioMasivoInvitacionesResponse lectura = service.consultar(loteId);
            if (!"EN_CURSO".equals(lectura.estado())) {
                return lectura;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("El envío no terminó a tiempo");
    }

    @Test
    void respondeAlInstanteElAvanceSeVeDesdeOtroHiloYAlFinalQuedaElDetalle() throws Exception {
        CountDownLatch trabajando = new CountDownLatch(1);
        CountDownLatch liberar = new CountDownLatch(1);
        AtomicReference<Integer> empresaEnElHilo = new AtomicReference<>();
        doAnswer(inv -> {
            empresaEnElHilo.set(SecurityUtils.getCurrentCompanyId());
            trabajando.countDown();
            liberar.await(10, TimeUnit.SECONDS);
            return null;
        }).when(apoderadoService).reenviarInvitacion(1L);
        doThrow(new MailDeliveryException("No pudimos enviar el correo de invitación"))
                .when(apoderadoService).reenviarInvitacion(2L);

        ReenvioMasivoInvitacionesResponse inicio = service.iniciar(null, List.of(1L, 2L));

        assertThat(inicio.estado()).isEqualTo("EN_CURSO");
        assertThat(inicio.total()).isEqualTo(2);
        assertThat(trabajando.await(5, TimeUnit.SECONDS)).isTrue();
        ReenvioMasivoInvitacionesResponse enMarcha = service.consultar(inicio.loteId());
        assertThat(enMarcha.estado()).isEqualTo("EN_CURSO");
        assertThat(enMarcha.procesadas()).isZero();

        liberar.countDown();
        ReenvioMasivoInvitacionesResponse fin = esperarFin(inicio.loteId());

        assertThat(fin.estado()).isEqualTo("TERMINADO");
        assertThat(fin.enviadas()).isEqualTo(1);
        assertThat(fin.fallidas()).isEqualTo(1);
        assertThat(fin.resultados()).extracting(r -> r.id() + ":" + r.estado())
                .containsExactly("1:ENVIADA", "2:FALLIDA");
        assertThat(fin.resultados().get(1).motivo()).isEqualTo("No pudimos enviar el correo de invitación");
        assertThat(empresaEnElHilo.get()).isEqualTo(company.getId());
    }

    @Test
    void mientrasUnEnvioCorreOtroDeLaMismaClinicaSeRechaza() throws Exception {
        CountDownLatch trabajando = new CountDownLatch(1);
        CountDownLatch liberar = new CountDownLatch(1);
        doAnswer(inv -> {
            trabajando.countDown();
            liberar.await(10, TimeUnit.SECONDS);
            return null;
        }).when(apoderadoService).reenviarInvitacion(anyLong());

        ReenvioMasivoInvitacionesResponse primero = service.iniciar(null, List.of(1L));
        assertThat(trabajando.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> service.iniciar(null, List.of(2L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("en curso");

        liberar.countDown();
        assertThat(esperarFin(primero.loteId()).estado()).isEqualTo("TERMINADO");
        assertThat(service.iniciar(null, List.of(3L)).estado()).isEqualTo("EN_CURSO");
    }
}
