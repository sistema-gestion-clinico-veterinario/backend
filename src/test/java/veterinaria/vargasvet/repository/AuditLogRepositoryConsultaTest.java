package veterinaria.vargasvet.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import veterinaria.vargasvet.domain.entity.AuditLog;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class AuditLogRepositoryConsultaTest {

    @Autowired private AuditLogRepository repositorio;
    @Autowired private jakarta.persistence.EntityManager entityManager;

    private static final int ANA = 1;
    private static final int BETO = 2;

    private void registrar(Integer persona, String accion, LocalDateTime momento) {
        repositorio.save(AuditLog.builder().timestamp(momento).userId(persona).companyId(7).action(accion)
                .module("Seguridad").details("detalle").build());
    }

    @Test
    void detectaUnaConsultaRecienteDeEsaPersona() {
        LocalDateTime ahora = LocalDateTime.of(2026, 10, 11, 12, 0);
        registrar(ANA, "CONSULTA_AUDITORIA", ahora.minusMinutes(3));

        assertThat(repositorio.existsByUserIdAndActionAndTimestampAfter(
                ANA, "CONSULTA_AUDITORIA", ahora.minusMinutes(10))).isTrue();
    }

    @Test
    void unaConsultaAntiguaNoCuentaParaLaVentana() {
        LocalDateTime ahora = LocalDateTime.of(2026, 10, 11, 12, 0);
        registrar(ANA, "CONSULTA_AUDITORIA", ahora.minusMinutes(30));

        assertThat(repositorio.existsByUserIdAndActionAndTimestampAfter(
                ANA, "CONSULTA_AUDITORIA", ahora.minusMinutes(10))).isFalse();
    }

    @Test
    void laConsultaDeOtraPersonaOOtraAccionNoCuenta() {
        LocalDateTime ahora = LocalDateTime.of(2026, 10, 11, 12, 0);
        registrar(BETO, "CONSULTA_AUDITORIA", ahora.minusMinutes(1));
        registrar(ANA, "LOGIN_EXITOSO", ahora.minusMinutes(1));

        assertThat(repositorio.existsByUserIdAndActionAndTimestampAfter(
                ANA, "CONSULTA_AUDITORIA", ahora.minusMinutes(10))).isFalse();
    }

    @Test
    void filtraPorLasPersonasIndicadasYSinFiltroDevuelveTodo() {
        LocalDateTime ahora = LocalDateTime.of(2026, 10, 11, 12, 0);
        registrar(ANA, "CREAR", ahora.minusMinutes(3));
        registrar(BETO, "CREAR", ahora.minusMinutes(2));

        var pagina = org.springframework.data.domain.PageRequest.of(0, 10);
        assertThat(repositorio.filterLogs(7, true, java.util.List.of(ANA), null, null, null, null, pagina)
                .getContent()).extracting(AuditLog::getUserId).containsExactly(ANA);
        assertThat(repositorio.filterLogs(7, false, java.util.List.of(-1), null, null, null, null, pagina)
                .getContent()).hasSize(2);
    }

    @Test
    void desvincularPersonaSoloAfectaALaPersonaYLaEmpresaIndicadas() {
        LocalDateTime ahora = LocalDateTime.of(2026, 10, 11, 12, 0);
        registrar(ANA, "CREAR", ahora);
        registrar(BETO, "CREAR", ahora);
        repositorio.save(AuditLog.builder().timestamp(ahora).userId(ANA).companyId(8).action("CREAR")
                .module("Seguridad").build());

        int afectados = repositorio.desvincularPersona(7, ANA);

        entityManager.flush();
        entityManager.clear();

        assertThat(afectados).isEqualTo(1);
        assertThat(repositorio.findAll()).extracting(AuditLog::getUserId, AuditLog::getCompanyId)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(null, 7),
                        org.assertj.core.groups.Tuple.tuple(BETO, 7),
                        org.assertj.core.groups.Tuple.tuple(ANA, 8));
    }
}
