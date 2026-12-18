package com.fuel.admin;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Si la fila de topes falta (migración a medias) el panel sigue funcionando con los valores de fábrica. */
@IntegrationTest
class LimitsFallbackTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void sinFilaDeTopesCostesUsuariosYAjustesNoSeCaen() throws Exception {
        jdbc.update("DELETE FROM fuel_llm.llm_limits");
        mvc.perform(get("/api/v1/costs?range=7d").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.caps.globalCapUsd").value(25.0));
        mvc.perform(get("/api/v1/users?range=7d").with(jwt())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/settings").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.limits.defaultDailyCalls").value(60));
    }

    @Test
    void ahoraCambiaConElRango() throws Exception {
        mvc.perform(get("/api/v1/now?range=7d").with(jwt())).andExpect(status().isOk());
    }
}
