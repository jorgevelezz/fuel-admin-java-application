package com.fuel.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** «Hoy» en los tests es el 17-12-2026 (Madrid); ver TestClockConfig. */
@IntegrationTest
class NowTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final UUID u1 = UUID.randomUUID();
    private final UUID u2 = UUID.randomUUID();

    private void call(String at, UUID user, String action, String model, Integer latency, String cost, String status) {
        jdbc.update("INSERT INTO fuel_llm.llm_call (id, user_id, action_key, model_name, latency_ms, cost_usd, status, created_at) "
                + "VALUES (?,?,?,?,?,?::numeric,?,?::timestamptz)",
                UUID.randomUUID(), user, action, model, latency, cost, status, at);
    }

    private ResultActions now(String range) throws Exception {
        return mvc.perform(get("/api/v1/now").param("range", range).with(jwt()));
    }

    private void seed() {
        // Hoy (Madrid) = desde 2026-12-16T23:00Z. 15:30 Madrid = 14:30Z.
        call("2026-12-17T08:10:00Z", u1, "chat", "haiku-5-5", 1000, "0.001000", "ok");          // 9h Madrid
        call("2026-12-17T08:50:00Z", u1, "chat", "haiku-5-5", 3000, "0.002000", "ok");          // 9h
        call("2026-12-17T14:00:00Z", u2, "meal-analysis", "sonnet-5-5", 9000, "0.013000", "ok");// 15h
        call("2026-12-17T14:10:00Z", u2, "chat", "haiku-5-5", 500, "0", "over_daily");           // error hace <1 h
        call("2026-12-16T22:30:00Z", u1, "chat", "haiku-5-5", 2000, "0.001000", "ok");          // ayer 23:30 Madrid
        call("2026-12-10T10:00:00Z", u1, "chat", "haiku-5-5", 2000, "0.005000", "ok");          // semana anterior, mismo mes
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, status) VALUES (?, 'a@x', 'active'), (?, 'b@x', 'active'), (?, 'c@x', 'deleted')",
                u1, u2, UUID.randomUUID());
        jdbc.update("INSERT INTO fuel_api.meal (id, user_id, date, source) VALUES (?,?,'2026-12-17','ai_photo'),(?,?,'2026-12-17','ai_photo'),"
                + "(?,?,'2026-12-17','manual'),(?,?,'2026-12-15','ai_text')",
                UUID.randomUUID(), u1, UUID.randomUUID(), u1, UUID.randomUUID(), u1, UUID.randomUUID(), u1);
        jdbc.update("INSERT INTO fuel_api.meal (id, user_id, date, source, deleted_at) VALUES (?,?,'2026-12-17','manual', now())",
                UUID.randomUUID(), u1);
        jdbc.update("INSERT INTO fuel_api.meal_analysis (id, user_id, mode, created_at) VALUES (?,?,'plato','2026-12-17T08:00:00Z'),(?,?,'texto','2026-12-17T08:00:00Z')",
                UUID.randomUUID(), u1, UUID.randomUUID(), u1);
        jdbc.update("INSERT INTO fuel_api.workout (id, user_id, date) VALUES (?,?,'2026-12-17')", UUID.randomUUID(), u1);
        jdbc.update("INSERT INTO fuel_api.weight_entry (user_id, date) VALUES (?,'2026-12-17')", u1);
    }

    @Test
    void sinTokenNoHayDatosYRangoMaloEs400() throws Exception {
        mvc.perform(get("/api/v1/now")).andExpect(status().isUnauthorized());
        now("1y").andExpect(status().isBadRequest());
    }

    @Test
    void baseVaciaDevuelveCerosSinFallar() throws Exception {
        now("today").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.aiCallsToday").value(0))
                .andExpect(jsonPath("$.kpis.latencyP95Ms").doesNotExist())
                .andExpect(jsonPath("$.kpis.costTodayUsd").value(0))
                .andExpect(jsonPath("$.recentCalls").isEmpty())
                .andExpect(jsonPath("$.activity.meals").value(0));
    }

    @Test
    void kpisDeHoyConLosDiasDeMadrid() throws Exception {
        seed();
        now("today").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.aiCallsToday").value(4))
                .andExpect(jsonPath("$.kpis.aiCallsYesterday").value(1))   // 22:30Z = 23:30 Madrid del 16
                .andExpect(jsonPath("$.kpis.activeUsersToday").value(2))
                .andExpect(jsonPath("$.kpis.totalAccounts").value(2))      // la cuenta borrada no cuenta
                .andExpect(jsonPath("$.kpis.latencyAvgMs").value(3375))
                .andExpect(jsonPath("$.kpis.slowestAction").value("meal-analysis"))
                .andExpect(jsonPath("$.kpis.costTodayUsd").value(0.016))
                .andExpect(jsonPath("$.kpis.costMonthUsd").value(0.022))
                .andExpect(jsonPath("$.services.errorsLastHour").value(1));
    }

    @Test
    void graficaPorHoraHoyFrenteAAyer() throws Exception {
        seed();
        String json = now("today").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode calls = new ObjectMapper().readTree(json).get("calls");
        assertThat(calls.get("granularity").asText()).isEqualTo("hour");
        assertThat(calls.get("labels")).hasSize(24);
        assertThat(calls.get("current").get(9).asLong()).isEqualTo(2);
        assertThat(calls.get("current").get(15).asLong()).isEqualTo(2);   // 15h Madrid = 14:00Z y 14:10Z
        assertThat(calls.get("current").get(16).isNull()).isTrue();        // todavía no ha llegado
        assertThat(calls.get("previous").get(23).asLong()).isEqualTo(1);
        assertThat(calls.get("previous").get(23).isNull()).isFalse();
    }

    @Test
    void graficaDeSieteDiasComparaConLosSieteAnteriores() throws Exception {
        seed();
        String json = now("7d").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode calls = new ObjectMapper().readTree(json).get("calls");
        assertThat(calls.get("granularity").asText()).isEqualTo("day");
        assertThat(calls.get("labels")).hasSize(7);
        assertThat(calls.get("current").get(6).asLong()).isEqualTo(4);   // hoy
        assertThat(calls.get("current").get(5).asLong()).isEqualTo(1);   // ayer
        long previous = 0;
        for (JsonNode n : calls.get("previous")) {
            previous += n.asLong();
        }
        assertThat(previous).isEqualTo(1);                               // la del día 10
    }

    @Test
    void ultimasLlamadasVienenOrdenadasYSinContenido() throws Exception {
        seed();
        String json = now("today").andReturn().getResponse().getContentAsString();
        JsonNode recent = new ObjectMapper().readTree(json).get("recentCalls");
        assertThat(recent).hasSize(6);
        assertThat(recent.get(0).get("status").asText()).isEqualTo("over_daily");
        assertThat(Instant.parse(recent.get(0).get("at").asText())).isEqualTo(Instant.parse("2026-12-17T14:10:00Z"));
        // sin contenido, pero con de quién era para poder abrir su ficha
        assertThat(recent.get(0).has("userId")).isTrue();
        assertThat(recent.get(0).has("prompt")).isFalse();
    }

    @Test
    void actividadCuentaSoloLoNoBorradoYAgrupaPorOrigen() throws Exception {
        seed();
        now("today")
                .andExpect(jsonPath("$.activity.meals").value(3))
                .andExpect(jsonPath("$.activity.mealsBySource.ai_photo").value(2))
                .andExpect(jsonPath("$.activity.mealsBySource.manual").value(1))
                .andExpect(jsonPath("$.activity.photoAnalyses").value(1))
                .andExpect(jsonPath("$.activity.workouts").value(1))
                .andExpect(jsonPath("$.activity.weighIns").value(1));
        now("7d").andExpect(jsonPath("$.activity.meals").value(4))        // suma la comida del día 15
                .andExpect(jsonPath("$.activity.mealsBySource.ai_text").value(1));
    }

    @Test
    void serviciosSinUrlSalenSinConfigurarYLaBaseOk() throws Exception {
        now("today")
                .andExpect(jsonPath("$.services.items[0].state").value("unconfigured"))
                .andExpect(jsonPath("$.services.items[1].state").value("unconfigured"))
                .andExpect(jsonPath("$.services.items[2].state").value("ok"));
    }
}
