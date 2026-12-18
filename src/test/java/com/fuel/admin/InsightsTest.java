package com.fuel.admin;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class InsightsTest {

    private static final UUID A = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID B = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private void seed() {
        // A se registró el lunes 7/12 y volvió la semana siguiente; B se registró la misma semana y no volvió
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, created_at) VALUES (?, 'a@x.es', '2026-12-08T10:00:00Z'), (?, 'b@x.es', '2026-12-09T10:00:00Z')", A, B);
        jdbc.update("INSERT INTO fuel_api.meal (id, user_id, date) VALUES (?, ?, '2026-12-08'), (?, ?, '2026-12-15'), (?, ?, '2026-12-09')",
                UUID.randomUUID(), A, UUID.randomUUID(), A, UUID.randomUUID(), B);
        jdbc.update("INSERT INTO fuel_llm.llm_call (id, user_id, action_key, status, created_at) VALUES "
                + "(?, ?, 'meal-analysis', 'ok', '2026-12-17T10:00:00Z'), (?, ?, 'meal-analysis', 'refused', '2026-12-17T10:05:00Z'), "
                + "(?, ?, 'chat', 'escalated', '2026-12-17T10:10:00Z'), (?, ?, 'chat', 'blocked', '2026-12-17T10:11:00Z')",
                UUID.randomUUID(), A, UUID.randomUUID(), A, UUID.randomUUID(), B, UUID.randomUUID(), B);
        jdbc.update("INSERT INTO fuel_api.meal_analysis (id, user_id, mode, rounds, created_at) VALUES (?, ?, 'plato', 1, '2026-12-17T09:00:00Z'), (?, ?, 'etiqueta', 3, '2026-12-17T09:30:00Z')",
                UUID.randomUUID(), A, UUID.randomUUID(), B);
    }

    @Test
    void exigenToken() throws Exception {
        for (String p : new String[] { "retention", "quality", "alerts", "infra" }) {
            mvc.perform(get("/api/v1/" + p)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void retencionPorSemanaDeAlta() throws Exception {
        seed();
        mvc.perform(get("/api/v1/retention").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts").value(2))
                .andExpect(jsonPath("$.active7d").value(1))
                .andExpect(jsonPath("$.cohorts[6].signups").value(2))
                .andExpect(jsonPath("$.cohorts[6].retained", org.hamcrest.Matchers.contains(2, 1)))
                // cada semana se abre en sus personas: semanas que volvió, última vez y enlace a la ficha
                .andExpect(jsonPath("$.cohorts[6].members.length()").value(2))
                .andExpect(jsonPath("$.cohorts[6].members[0].weeks", org.hamcrest.Matchers.contains(true, true)))
                .andExpect(jsonPath("$.cohorts[6].members[0].userId").isNotEmpty())
                .andExpect(jsonPath("$.cohorts[6].members[1].weeks", org.hamcrest.Matchers.contains(true, false)));
    }

    @Test
    void calidadSoloCuentaLlamadasQueSeIntentaron() throws Exception {
        seed();
        mvc.perform(get("/api/v1/quality?range=7d").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.calls").value(3))       // 'blocked' no cuenta
                .andExpect(jsonPath("$.successful").value(2))
                .andExpect(jsonPath("$.problems").value(1))
                .andExpect(jsonPath("$.analyses.total").value(2))
                .andExpect(jsonPath("$.analyses.overTwoRounds").value(1))
                .andExpect(jsonPath("$.analyses.avgRounds").value(2.0))
                .andExpect(jsonPath("$.analyses.rounds['1']").value(1))
                .andExpect(jsonPath("$.analyses.rounds['3']").value(1))
                .andExpect(jsonPath("$.analyses.saved").value(0))
                .andExpect(jsonPath("$.daily.length()").value(7))
                .andExpect(jsonPath("$.daily[6].day").value("17/12"))
                .andExpect(jsonPath("$.daily[6].calls").value(3))
                .andExpect(jsonPath("$.daily[6].problems").value(1))
                // lo que fue mal dice quién, qué acción y cuándo, para poder ir a verlo
                .andExpect(jsonPath("$.recentProblems.length()").value(1))
                .andExpect(jsonPath("$.recentProblems[0].status").value("refused"))
                .andExpect(jsonPath("$.recentProblems[0].userId").value(A.toString()))
                .andExpect(jsonPath("$.recentProblems[0].user").isNotEmpty());
        mvc.perform(get("/api/v1/quality?range=1y").with(jwt())).andExpect(status().isBadRequest());
    }

    @Test
    void alertasYCorreoSinConectar() throws Exception {
        jdbc.update("INSERT INTO fuel_llm.llm_model (id, model_name) VALUES ('m1','claude-haiku-5-5')");
        jdbc.update("INSERT INTO fuel_llm.llm_action (key, model_id, enabled) VALUES ('chat','m1',false)");
        mvc.perform(get("/api/v1/alerts").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.alerts[?(@.title=='Acción pausada: chat')].level").value("warn"))
                .andExpect(jsonPath("$.email.configured").value(false));
    }

    @Test
    void infraDevuelveTamanoYTablas() throws Exception {
        mvc.perform(get("/api/v1/infra").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.dbBytes").isNumber())
                .andExpect(jsonPath("$.dbLimitBytes").value(1073741824L))
                .andExpect(jsonPath("$.billingConnected").value(false));
    }
}
