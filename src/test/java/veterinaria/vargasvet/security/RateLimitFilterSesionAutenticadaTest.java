package veterinaria.vargasvet.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitFilterSesionAutenticadaTest {

    private RateLimitFilter filter;
    private FilterChain chain;

    @BeforeEach
    void setUp() {
        ClientIpResolver ipResolver = mock(ClientIpResolver.class);
        when(ipResolver.resolve(any())).thenReturn("203.0.113.7");
        filter = new RateLimitFilter(mock(SharedRateLimitService.class), ipResolver);
        chain = mock(FilterChain.class);
    }

    @AfterEach
    void limpiarContexto() {
        SecurityContextHolder.clearContext();
    }

    private void autenticarComo(int id, String correo, int empresa) {
        UsuarioPrincipal principal = new UsuarioPrincipal(id, correo, null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), empresa);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private int consultar() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/me/navigation");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response.getStatus();
    }

    @Test
    void unUsuarioAutenticadoNoQuedaLimitadoPorElTopeDeAnonimos() throws Exception {
        autenticarComo(7, "ana@example.test", 1);

        for (int i = 1; i <= 150; i++) {
            assertThat(consultar()).as("petición %d", i).isEqualTo(200);
        }
    }

    @Test
    void elTopeDeUnUsuarioAutenticadoSonDoscientasPorMinuto() throws Exception {
        autenticarComo(7, "ana@example.test", 1);

        for (int i = 1; i <= 200; i++) {
            assertThat(consultar()).as("petición %d", i).isEqualTo(200);
        }
        assertThat(consultar()).isEqualTo(429);
    }

    @Test
    void dosUsuariosDeLaMismaIpNoComparteUnMismoCupo() throws Exception {
        autenticarComo(7, "ana@example.test", 1);
        for (int i = 0; i < 200; i++) {
            consultar();
        }
        assertThat(consultar()).isEqualTo(429);

        autenticarComo(8, "luis@example.test", 1);

        assertThat(consultar()).isEqualTo(200);
    }

    @Test
    void elMismoCorreoEnDosClinicasTieneCupoSeparado() throws Exception {
        autenticarComo(7, "ana@example.test", 1);
        for (int i = 0; i < 200; i++) {
            consultar();
        }
        assertThat(consultar()).isEqualTo(429);

        autenticarComo(9, "ana@example.test", 2);

        assertThat(consultar()).isEqualTo(200);
    }

    @Test
    void sinSesionSigueAplicandoElTopeDeSesentaPorIp() throws Exception {
        for (int i = 1; i <= 60; i++) {
            assertThat(consultar()).as("petición %d", i).isEqualTo(200);
        }
        assertThat(consultar()).isEqualTo(429);
    }
}
