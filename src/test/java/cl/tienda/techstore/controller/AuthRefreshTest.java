package cl.tienda.techstore.controller;

import cl.tienda.techstore.model.Usuario;
import cl.tienda.techstore.repository.UsuarioRepository;
import cl.tienda.techstore.security.JwtAuthenticationFilter;
import cl.tienda.techstore.security.JwtUtil;
import cl.tienda.techstore.security.SecurityConfig;
import cl.tienda.techstore.service.AuthService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Renovación del token JWT (POST /api/auth/refresh). El repositorio es simulado: no se conecta a MySQL
@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, JwtUtil.class, AuthService.class})
class AuthRefreshTest {

    private static final String RUT = "12345678-5";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtUtil jwtUtil;

    @MockitoBean
    private UsuarioRepository usuarioRepository;

    @Test
    void conTokenVigenteEntregaUnTokenNuevoYValido() throws Exception {
        when(usuarioRepository.findByRut(RUT)).thenReturn(Optional.of(new Usuario(RUT, "hash", "VENDEDOR")));
        String tokenActual = jwtUtil.generarToken(RUT, "VENDEDOR");
        Thread.sleep(1100); // el token nuevo debe tener otra fecha de emisión

        String json = mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer " + tokenActual))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rut").value(RUT))
                .andExpect(jsonPath("$.rol").value("VENDEDOR"))
                .andExpect(jsonPath("$.mensaje").value("Token renovado correctamente"))
                .andReturn().getResponse().getContentAsString();

        String tokenNuevo = JsonPath.read(json, "$.token");
        assertThat(tokenNuevo).isNotEqualTo(tokenActual);
        assertThat(jwtUtil.validarToken(tokenNuevo)).isTrue();
        assertThat(jwtUtil.extraerExpiracion(tokenNuevo)).isAfter(jwtUtil.extraerExpiracion(tokenActual));
    }

    @Test
    void elTokenNuevoLlevaElRolActualDeLaBaseDeDatos() throws Exception {
        // El token se emitió como CLIENTE, pero en MySQL el usuario ahora es VENDEDOR
        when(usuarioRepository.findByRut(RUT)).thenReturn(Optional.of(new Usuario(RUT, "hash", "VENDEDOR")));
        String tokenActual = jwtUtil.generarToken(RUT, "CLIENTE");

        mvc.perform(post("/api/v1/auth/refresh").header("Authorization", "Bearer " + tokenActual))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rol").value("VENDEDOR"));
    }

    @Test
    void sinCabeceraAuthorizationResponde401() throws Exception {
        mvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void conTokenAlteradoResponde401() throws Exception {
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer token.falso.123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("No autorizado"));
    }

    @Test
    void unTokenVencidoNoSePuedeRenovar() throws Exception {
        long duracionOriginal = jwtUtil.getExpirationMs();
        ReflectionTestUtils.setField(jwtUtil, "expirationMs", -60_000L);
        String tokenVencido = jwtUtil.generarToken(RUT, "VENDEDOR");
        ReflectionTestUtils.setField(jwtUtil, "expirationMs", duracionOriginal);

        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer " + tokenVencido))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void siElUsuarioFueEliminadoNoSeRenueva() throws Exception {
        when(usuarioRepository.findByRut(RUT)).thenReturn(Optional.empty());
        String tokenActual = jwtUtil.generarToken(RUT, "VENDEDOR");

        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer " + tokenActual))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.mensaje").value("El usuario del token ya no existe"));
    }
}
