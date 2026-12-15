package veterinaria.vargasvet.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActiveCompanyContextSegundoPlanoTest {

    @Test
    void dentroDeLaTareaDevuelveLaEmpresaFijadaYAlSalirLaLibera() {
        assertThat(ActiveCompanyContext.get()).isNull();

        ActiveCompanyContext.ejecutarCon(5, () -> assertThat(ActiveCompanyContext.get()).isEqualTo(5));

        assertThat(ActiveCompanyContext.get()).isNull();
    }

    @Test
    void laLiberaAunqueLaTareaFalle() {
        assertThatThrownBy(() -> ActiveCompanyContext.ejecutarCon(5, () -> {
            throw new IllegalStateException("falló");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(ActiveCompanyContext.get()).isNull();
    }

    @Test
    void lasTareasAnidadasRestauranLaEmpresaAnterior() {
        ActiveCompanyContext.ejecutarCon(5, () -> {
            ActiveCompanyContext.ejecutarCon(8, () -> assertThat(ActiveCompanyContext.get()).isEqualTo(8));
            assertThat(ActiveCompanyContext.get()).isEqualTo(5);
        });
    }
}
