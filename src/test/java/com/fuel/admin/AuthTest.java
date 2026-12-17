package com.fuel.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class AuthTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;

    @BeforeEach
    void users() {
        user("admin@fuel.test", "admin", "active");
        user("otro-admin@fuel.test", "admin", "active");   // admin en la BD pero fuera de la lista de correos
        user("user@fuel.test", "user", "active");
        user("bloqueado@fuel.test", "admin", "blocked");
    }

    private void user(String email, String role, String status) {
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, password_hash, role, status) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), email, encoder.encode("clave-buena"), role, status);
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String pass) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + pass + "\"}"));
    }

    @Test
    void adminEntraYElTokenAbreLosEndpoints() throws Exception {
        String body = login("Admin@Fuel.test", "clave-buena").andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.email").value("admin@fuel.test"))
                .andReturn().getResponse().getContentAsString();
        String token = body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
        mvc.perform(get("/api/v1/now").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }

    @Test
    void claveMalaCorreoFueraDeListaRolUserOBloqueadoDan401() throws Exception {
        login("admin@fuel.test", "mala").andExpect(status().isUnauthorized());
        login("otro-admin@fuel.test", "clave-buena").andExpect(status().isUnauthorized());
        login("user@fuel.test", "clave-buena").andExpect(status().isUnauthorized());
        login("bloqueado@fuel.test", "clave-buena").andExpect(status().isUnauthorized());
        login("nadie@fuel.test", "clave-buena").andExpect(status().isUnauthorized());
    }

    @Test
    void sinTokenOTokenFalsoNoSePasa() throws Exception {
        mvc.perform(get("/api/v1/now")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/now").header("Authorization", "Bearer abc.def.ghi")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/health")).andExpect(status().isOk());
    }

    @Test
    void loginExigeCampos() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }
}
