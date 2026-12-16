package veterinaria.vargasvet.ers.seguridad;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import jakarta.servlet.http.Cookie;
import veterinaria.vargasvet.ClaveDePrueba;
import veterinaria.vargasvet.domain.entity.Role;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.dto.Mail;
import veterinaria.vargasvet.repository.CodigoRecuperacionPlataformaRepository;
import veterinaria.vargasvet.repository.RoleRepository;
import veterinaria.vargasvet.repository.SegundoFactorPlataformaRepository;
import veterinaria.vargasvet.security.CifradoSegundoFactor;
import veterinaria.vargasvet.security.Totp;
import veterinaria.vargasvet.service.EmailService;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc(print = org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint.NONE)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(ConfiguracionDePruebaSeguridad.class)
@TestPropertySource(locations = {"file:src/main/resources/application.properties", "classpath:aislamiento.properties"},
        properties = "spring.datasource.url=jdbc:h2:mem:vargasvet_segundo_factor_api;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class SegundoFactorEnLaApiIntegrationTest {

    private static final String RAIZ = "/auth/admin-login";
    private static final String CLAVE_AJENA = ClaveDePrueba.nueva();
    private static final String INVALIDAS = "Credenciales inválidas";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder codificador;
    @Autowired private RoleRepository roles;
    @Autowired private ObjectMapper json;
    @Autowired private SegundoFactorPlataformaRepository factores;
    @Autowired private CodigoRecuperacionPlataformaRepository recuperacion;
    @Autowired private CifradoSegundoFactor cifrado;
    @Autowired private DosEmpresasSembradas sembrador;
    @MockitoBean private EmailService correo;

    private Integer conFactor;
    private List<String> codigosDeRecuperacion;
    private Integer sinFactor;
    private DosEmpresasSembradas.Empresa clinica;
    private Integer porEnrolar;
    private List<String> codigosParaReset;
    private List<String> codigosParaCorreo;

    @BeforeAll
    void sembrar() {
        conFactor = cuentaDePlataforma("con.factor");
        codigosDeRecuperacion = SegundoFactorDePrueba.sembrar(conFactor, 4, factores, recuperacion, cifrado);
        sinFactor = cuentaDePlataforma("sin.factor");
        clinica = sembrador.sembrar("TKS");
        porEnrolar = cuentaDePlataforma("por.enrolar");
        codigosParaReset = SegundoFactorDePrueba.sembrar(cuentaDePlataforma("para.reset"), 6, factores, recuperacion, cifrado);
        codigosParaCorreo = SegundoFactorDePrueba.sembrar(cuentaDePlataforma("para.correo"), 6, factores, recuperacion, cifrado);
    }

    @BeforeEach
    void capturarCorreo() {
        when(correo.createMail(anyString(), anyString(), any())).thenAnswer(invocacion -> {
            Mail mail = new Mail();
            mail.setTo(invocacion.getArgument(0));
            mail.setModel(invocacion.getArgument(2));
            return mail;
        });
    }

    private Integer cuentaDePlataforma(String username) {
        Role existente = roles.findAll().stream().filter(r -> r.getPurpose() == RolePurpose.PLATFORM_ADMIN).findFirst().orElse(null);
        if (existente == null) {
            Role nuevo = new Role();
            nuevo.setName("ROLE_SUPER_ADMIN_PRUEBA");
            nuevo.setScope(RoleScope.PLATFORM);
            nuevo.setPurpose(RolePurpose.PLATFORM_ADMIN);
            existente = roles.save(nuevo);
        }
        Integer rol = existente.getId();
        jdbc.update("INSERT INTO usuario (email, username, nombre, apellido, dni, activo, email_verified, company_id) "
                + "VALUES (?, ?, 'Plataforma', 'Soporte', ?, TRUE, TRUE, NULL)",
                username + "@softvet.test", username, String.valueOf(70000000 + Math.abs(username.hashCode() % 9999999)));
        Integer id = jdbc.queryForObject("SELECT id FROM usuario WHERE username = ?", Integer.class, username);
        jdbc.update("INSERT INTO usuario_empresa_credencial (usuario_id, company_id, password, password_changed, credentials_version, "
                + "activada_con_google, created_at, updated_at) VALUES (?, NULL, ?, TRUE, 0, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                id, codificador.encode(DosEmpresasSembradas.CLAVE));
        jdbc.update("INSERT INTO usuario_por_rol (usuario_id, rol_id, company_id, created_at) VALUES (?, ?, NULL, CURRENT_TIMESTAMP)", id, rol);
        return id;
    }

    private MvcResult enviar(String ruta, ObjectNode cuerpo) throws Exception {
        MockHttpServletRequestBuilder peticion = post(ruta).header("Origin", "http://localhost:4200")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo.toString());
        return mvc.perform(peticion).andReturn();
    }

    private ObjectNode cuerpo(String... pares) {
        ObjectNode nodo = json.createObjectNode();
        for (int i = 0; i < pares.length; i += 2) {
            nodo.put(pares[i], pares[i + 1]);
        }
        return nodo;
    }

    private JsonNode leer(MvcResult resultado) throws Exception {
        return json.readTree(resultado.getResponse().getContentAsString());
    }

    private MvcResult iniciarSesion(String username, String clave, String codigo) throws Exception {
        ObjectNode cuerpo = cuerpo("username", username, "password", clave);
        if (codigo != null) {
            cuerpo.put("codigo", codigo);
        }
        return enviar(RAIZ, cuerpo);
    }

    @Test
    void elInicioDeSesionDePlataformaExigeElCodigo() throws Exception {
        MvcResult resultado = iniciarSesion("con.factor", DosEmpresasSembradas.CLAVE, null);

        assertThat(resultado.getResponse().getStatus()).isEqualTo(400);
        assertThat(resultado.getResponse().getCookies()).isEmpty();
    }

    @Test
    void unCodigoIncorrectoDaElMismoErrorQueUnaContrasenaIncorrectaYNoEntregaSesion() throws Exception {
        MvcResult codigoMalo = iniciarSesion("con.factor", DosEmpresasSembradas.CLAVE, "000000");
        MvcResult claveMala = iniciarSesion("con.factor", CLAVE_AJENA, codigosDeRecuperacion.get(3));
        MvcResult cuentaInexistente = iniciarSesion("no.existe", DosEmpresasSembradas.CLAVE, "000000");

        for (MvcResult resultado : List.of(codigoMalo, claveMala, cuentaInexistente)) {
            assertThat(resultado.getResponse().getStatus()).isEqualTo(401);
            assertThat(leer(resultado).path("message").asText()).isEqualTo(INVALIDAS);
            assertThat(resultado.getResponse().getCookies()).isEmpty();
        }
    }

    @Test
    void unaCuentaSinSegundoFactorActivoNoEntraNiConElCodigoDeUnaApp() throws Exception {
        MvcResult resultado = iniciarSesion("sin.factor", DosEmpresasSembradas.CLAVE, "123456");

        assertThat(resultado.getResponse().getStatus()).isEqualTo(401);
        assertThat(leer(resultado).path("message").asText()).isEqualTo(INVALIDAS);
    }

    @Test
    void unCodigoDeRecuperacionDaSesionUnaSolaVez() throws Exception {
        String codigo = codigosDeRecuperacion.get(0);

        MvcResult primera = iniciarSesion("con.factor", DosEmpresasSembradas.CLAVE, codigo);
        MvcResult segunda = iniciarSesion("con.factor", DosEmpresasSembradas.CLAVE, codigo);

        assertThat(primera.getResponse().getStatus()).as(primera.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(primera.getResponse().getCookies()).isNotEmpty();
        assertThat(segunda.getResponse().getStatus()).isEqualTo(401);
        assertThat(segunda.getResponse().getCookies()).isEmpty();
    }

    @Test
    void lasRutasDelSegundoFactorEstanAbiertasPeroNoRevelanQueCuentasExisten() throws Exception {
        MvcResult existente = enviar(RAIZ + "/segundo-factor/solicitar", cuerpo("username", "sin.factor"));
        MvcResult inexistente = enviar(RAIZ + "/segundo-factor/solicitar", cuerpo("username", "no.existe.nunca"));
        MvcResult conFactorActivo = enviar(RAIZ + "/segundo-factor/solicitar", cuerpo("username", "con.factor"));

        for (MvcResult resultado : List.of(existente, inexistente, conFactorActivo)) {
            assertThat(resultado.getResponse().getStatus()).isEqualTo(200);
            assertThat(leer(resultado).path("message").asText()).contains("Si la cuenta corresponde");
        }
        ArgumentCaptor<Mail> enviados = ArgumentCaptor.forClass(Mail.class);
        verify(correo).sendEmailWithRetry(enviados.capture(), anyString());
        assertThat(enviados.getValue().getTo()).isEqualTo("sin.factor@softvet.test");
    }

    @Test
    void unEnlaceInventadoOUnaContrasenaVaciaSeRechazan() throws Exception {
        MvcResult inventado = enviar(RAIZ + "/segundo-factor/iniciar", cuerpo("token", "inventado", "password", DosEmpresasSembradas.CLAVE));
        MvcResult sinClave = enviar(RAIZ + "/segundo-factor/iniciar", cuerpo("token", "inventado"));
        MvcResult sinCodigo = enviar(RAIZ + "/segundo-factor/confirmar", cuerpo("token", "inventado", "password", DosEmpresasSembradas.CLAVE));

        assertThat(inventado.getResponse().getStatus()).isEqualTo(404);
        assertThat(sinClave.getResponse().getStatus()).isEqualTo(400);
        assertThat(sinCodigo.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void elEnrolamientoPorCorreoActivaElFactorYDespuesSeEntraConElCodigoDeLaApp() throws Exception {
        enviar(RAIZ + "/segundo-factor/solicitar", cuerpo("username", "por.enrolar"));
        ArgumentCaptor<Mail> enviados = ArgumentCaptor.forClass(Mail.class);
        verify(correo).sendEmailWithRetry(enviados.capture(), anyString());
        String enlace = (String) enviados.getValue().getModel().get("enlace");
        assertThat(enlace).startsWith("http://localhost:4200/admin/segundo-factor#token=");
        String token = enlace.substring(enlace.indexOf("#token=") + 7);

        MvcResult claveMala = enviar(RAIZ + "/segundo-factor/iniciar", cuerpo("token", token, "password", CLAVE_AJENA));
        assertThat(claveMala.getResponse().getStatus()).isEqualTo(401);

        MvcResult inicio = enviar(RAIZ + "/segundo-factor/iniciar", cuerpo("token", token, "password", DosEmpresasSembradas.CLAVE));
        assertThat(inicio.getResponse().getStatus()).as(inicio.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(inicio.getResponse().getHeader("Cache-Control")).contains("no-store");
        String secreto = leer(inicio).path("data").path("secreto").asText();
        assertThat(leer(inicio).path("data").path("uri").asText()).startsWith("otpauth://totp/SoftVet:por.enrolar?secret=" + secreto);

        long paso = Totp.pasoDe(java.time.Instant.now());
        String codigo = Totp.codigo(Totp.decodificarBase32(secreto), paso);
        MvcResult confirmacion = enviar(RAIZ + "/segundo-factor/confirmar",
                cuerpo("token", token, "password", DosEmpresasSembradas.CLAVE, "codigo", codigo));
        assertThat(confirmacion.getResponse().getStatus()).as(confirmacion.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(confirmacion.getResponse().getHeader("Cache-Control")).contains("no-store");
        List<String> codigos = new ArrayList<>();
        leer(confirmacion).path("data").path("codigosRecuperacion").forEach(c -> codigos.add(c.asText()));
        assertThat(codigos).hasSize(10);

        long usado = factores.findById(porEnrolar).orElseThrow().getUltimoPaso();
        String siguiente = Totp.codigo(Totp.decodificarBase32(secreto), usado + 1);
        MvcResult sesion = iniciarSesion("por.enrolar", DosEmpresasSembradas.CLAVE, siguiente);
        MvcResult repetido = iniciarSesion("por.enrolar", DosEmpresasSembradas.CLAVE, siguiente);
        MvcResult conRecuperacion = iniciarSesion("por.enrolar", DosEmpresasSembradas.CLAVE, codigos.get(0));

        assertThat(sesion.getResponse().getStatus()).as(sesion.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(sesion.getResponse().getCookies()).isNotEmpty();
        assertThat(repetido.getResponse().getStatus()).isEqualTo(401);
        assertThat(conRecuperacion.getResponse().getStatus()).isEqualTo(200);

        MvcResult enlaceReutilizado = enviar(RAIZ + "/segundo-factor/iniciar", cuerpo("token", token, "password", DosEmpresasSembradas.CLAVE));
        assertThat(enlaceReutilizado.getResponse().getStatus()).isEqualTo(404);
        ArgumentCaptor<Mail> avisos = ArgumentCaptor.forClass(Mail.class);
        verify(correo, atLeastOnce()).sendEmail(avisos.capture(), anyString());
        List<Object> titulos = avisos.getAllValues().stream().map(aviso -> aviso.getModel().get("titulo")).toList();
        long activaciones = titulos.stream().filter("segundo factor activado"::equals).count();
        long recuperaciones = titulos.stream().filter("código de recuperación usado"::equals).count();
        assertThat(activaciones).as("uno por administrador de plataforma").isPositive();
        assertThat(recuperaciones).isEqualTo(activaciones);
        assertThat(titulos).as("tres inicios de sesión no generan avisos propios").hasSize((int) (activaciones + recuperaciones));
    }

    private String enlaceDeRestablecimientoPara(String correoDeLaCuenta) throws Exception {
        MvcResult pedido = enviar("/auth/forgot-password", cuerpo("email", correoDeLaCuenta));
        assertThat(pedido.getResponse().getStatus()).isEqualTo(200);
        ArgumentCaptor<Mail> enviados = ArgumentCaptor.forClass(Mail.class);
        verify(correo).sendEmailWithRetry(enviados.capture(), anyString());
        String url = (String) enviados.getValue().getModel().get("resetUrl");
        assertThat(url).contains("/reset-password#token=");
        return url.substring(url.indexOf("#token=") + 7);
    }

    @Test
    void restablecerLaContrasenaDePlataformaExigeUnCodigoValidoYLoGastaUnaVez() throws Exception {
        String nueva = ClaveDePrueba.nueva();
        String token = enlaceDeRestablecimientoPara("para.reset@softvet.test");

        MvcResult sinCodigo = enviar("/auth/reset-password", cuerpo("token", token, "newPassword", nueva));
        MvcResult codigoMalo = enviar("/auth/reset-password", cuerpo("token", token, "newPassword", nueva, "codigo", "000000"));
        MvcResult conClaveAnterior = iniciarSesion("para.reset", DosEmpresasSembradas.CLAVE, codigosParaReset.get(5));

        assertThat(sinCodigo.getResponse().getStatus()).isEqualTo(400);
        assertThat(leer(sinCodigo).path("message").asText()).contains("código de verificación");
        assertThat(codigoMalo.getResponse().getStatus()).isEqualTo(400);
        assertThat(conClaveAnterior.getResponse().getStatus()).as("la clave sigue siendo la anterior").isEqualTo(200);

        MvcResult restablecida = enviar("/auth/reset-password",
                cuerpo("token", token, "newPassword", nueva, "codigo", codigosParaReset.get(0)));
        assertThat(restablecida.getResponse().getStatus()).as(restablecida.getResponse().getContentAsString()).isEqualTo(200);

        MvcResult conLaNueva = iniciarSesion("para.reset", nueva, codigosParaReset.get(1));
        MvcResult conLaVieja = iniciarSesion("para.reset", DosEmpresasSembradas.CLAVE, codigosParaReset.get(2));
        MvcResult enlaceGastado = enviar("/auth/reset-password",
                cuerpo("token", token, "newPassword", ClaveDePrueba.nueva(), "codigo", codigosParaReset.get(3)));
        assertThat(conLaNueva.getResponse().getStatus()).isEqualTo(200);
        assertThat(conLaVieja.getResponse().getStatus()).isEqualTo(401);
        assertThat(enlaceGastado.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void elCambioDeCorreoDeLaCuentaDePlataformaExigeUnCodigoValido() throws Exception {
        when(correo.sendEmailWithRetry(any(), anyString())).thenReturn(CompletableFuture.completedFuture(true));
        MvcResult sesion = iniciarSesion("para.correo", DosEmpresasSembradas.CLAVE, codigosParaCorreo.get(0));
        assertThat(sesion.getResponse().getStatus()).isEqualTo(200);
        Cookie[] cookies = sesion.getResponse().getCookies();

        MvcResult sinCodigo = cambiarCorreo(cookies, null);
        MvcResult codigoMalo = cambiarCorreo(cookies, "000000");
        MvcResult claveMala = enviarConSesion("/auth/email-change/request", cookies,
                cuerpo("currentPassword", CLAVE_AJENA, "newEmail", "nuevo.plataforma@softvet.test",
                        "codigo", codigosParaCorreo.get(4)));
        MvcResult conCodigo = cambiarCorreo(cookies, codigosParaCorreo.get(1));
        MvcResult repetido = cambiarCorreo(cookies, codigosParaCorreo.get(1));

        assertThat(sinCodigo.getResponse().getStatus()).isEqualTo(400);
        assertThat(leer(sinCodigo).path("message").asText()).contains("código de verificación");
        assertThat(codigoMalo.getResponse().getStatus()).isEqualTo(400);
        assertThat(claveMala.getResponse().getStatus()).isEqualTo(401);
        assertThat(conCodigo.getResponse().getStatus()).as(conCodigo.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(repetido.getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT email FROM usuario WHERE username = 'para.correo'", String.class))
                .as("el correo no cambia hasta confirmar ambas direcciones").isEqualTo("para.correo@softvet.test");
    }

    private MvcResult cambiarCorreo(Cookie[] sesion, String codigo) throws Exception {
        ObjectNode cuerpo = cuerpo("currentPassword", DosEmpresasSembradas.CLAVE, "newEmail", "nuevo.plataforma@softvet.test");
        if (codigo != null) {
            cuerpo.put("codigo", codigo);
        }
        return enviarConSesion("/auth/email-change/request", sesion, cuerpo);
    }

    private MvcResult enviarConSesion(String ruta, Cookie[] sesion, ObjectNode cuerpo) throws Exception {
        return mvc.perform(post(ruta).header("Origin", "http://localhost:4200").cookie(sesion)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo.toString())).andReturn();
    }

    @Test
    void elPersonalDeUnaClinicaNoUsaNiPideElSegundoFactorAlIniciarSesionNiAlCambiarElCorreo() throws Exception {
        when(correo.sendEmailWithRetry(any(), anyString())).thenReturn(CompletableFuture.completedFuture(true));

        MvcResult sesion = enviar("/auth/login", cuerpo("slug", clinica.slug(), "username", "admin.tks",
                "password", DosEmpresasSembradas.CLAVE));
        assertThat(sesion.getResponse().getStatus()).as(sesion.getResponse().getContentAsString()).isEqualTo(200);

        MvcResult cambio = mvc.perform(post("/auth/email-change/request").header("Origin", "http://localhost:4200")
                .header("X-Company-Slug", clinica.slug()).cookie(sesion.getResponse().getCookies())
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo("currentPassword", DosEmpresasSembradas.CLAVE, "newEmail", "otro.admin@tks.test").toString()))
                .andReturn();
        assertThat(cambio.getResponse().getStatus()).as(cambio.getResponse().getContentAsString()).isEqualTo(200);
    }

    @Test
    void elPersonalDeUnaClinicaRestableceSuContrasenaSinCodigo() throws Exception {
        MvcResult pedido = enviar("/auth/forgot-password", cuerpo("email", "sinpermisos.tks@tks.test", "slug", clinica.slug()));
        assertThat(pedido.getResponse().getStatus()).isEqualTo(200);
        ArgumentCaptor<Mail> enviados = ArgumentCaptor.forClass(Mail.class);
        verify(correo).sendEmailWithRetry(enviados.capture(), anyString());
        String url = (String) enviados.getValue().getModel().get("resetUrl");
        String token = url.substring(url.indexOf("#token=") + 7);

        String nueva = ClaveDePrueba.nueva();
        MvcResult restablecida = enviar("/auth/reset-password", cuerpo("token", token, "newPassword", nueva));

        assertThat(restablecida.getResponse().getStatus()).as(restablecida.getResponse().getContentAsString()).isEqualTo(200);
        MvcResult conLaNueva = enviar("/auth/login", cuerpo("slug", clinica.slug(), "username", "sinpermisos.tks",
                "password", nueva));
        assertThat(conLaNueva.getResponse().getStatus()).as(conLaNueva.getResponse().getContentAsString()).isEqualTo(200);
    }

    @Test
    void unaCuentaDeClinicaNoPuedeEntrarPorLaPuertaDePlataforma() throws Exception {
        MvcResult resultado = iniciarSesion("admin.tks", DosEmpresasSembradas.CLAVE, "123456");

        assertThat(resultado.getResponse().getStatus()).isEqualTo(401);
        assertThat(resultado.getResponse().getCookies()).isEmpty();
    }
}
