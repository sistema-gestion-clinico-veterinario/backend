package veterinaria.vargasvet.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class PlazoDerechosTest {

    private static final LocalDate LUNES = LocalDate.of(2026, 12, 7);

    @Test
    void cuentaSoloDiasHabilesHastaLaFechaLimite() {
        assertThat(PlazoDerechos.diasHabilesRestantes(LUNES, LUNES.plusDays(4))).isEqualTo(4);
        assertThat(PlazoDerechos.diasHabilesRestantes(LUNES.plusDays(4), LUNES.plusDays(7))).isEqualTo(1);
        assertThat(PlazoDerechos.diasHabilesRestantes(LUNES, LUNES)).isZero();
    }

    @Test
    void avisaDesdeTresDiasHabilesAntesDeVencer() {
        assertThat(PlazoDerechos.proximaAVencer(LUNES, LUNES)).isTrue();
        assertThat(PlazoDerechos.proximaAVencer(LUNES, LUNES.plusDays(3))).isTrue();
        assertThat(PlazoDerechos.proximaAVencer(LUNES, LUNES.plusDays(4))).isFalse();
    }

    @Test
    void unaSolicitudYaVencidaNoEsProximaAVencer() {
        assertThat(PlazoDerechos.proximaAVencer(LUNES, LUNES.minusDays(1))).isFalse();
    }

    @Test
    void resolverElMismoDiaDelLimiteEsDentroDelPlazo() {
        assertThat(PlazoDerechos.resueltaEnPlazo(LUNES.atTime(18, 30), LUNES)).isTrue();
        assertThat(PlazoDerechos.resueltaEnPlazo(LUNES.plusDays(1).atStartOfDay(), LUNES)).isFalse();
        assertThat(PlazoDerechos.resueltaEnPlazo((LocalDateTime) null, LUNES)).isFalse();
    }
}
