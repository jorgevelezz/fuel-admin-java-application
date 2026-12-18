package com.fuel.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** «Hoy» en los tests es el 17-12-2026 (Madrid); el mes tiene 31 días, quedan 14. Ver TestClockConfig. */
@IntegrationTest
class CostsTest {

    private static final UUID U1 = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID U2 = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private void call(String at, UUID user, String action, String model, String cost, int in, int out, int cache, Integer lat, String status) {
        jdbc.update("INSERT INTO fuel_llm.llm_call (id, user_id, action_key, model_name, cost_usd, input_tokens, output_tokens, "
                + "cache_read_tokens, latency_ms, status, created_at) VALUES (?,?,?,?,?::numeric,?,?,?,?,?,?::timestamptz)",
                UUID.randomUUID(), user, action, model, cost, in, out, cache, lat, status, at);
    }

    private ResultActions costs(String range) throws Exception {
        return mvc.perform(get("/api/v1/costs").param("range", range).with(jwt()));
    }

    private void seed() {
        call("2026-12-17T10:00:00Z", U1, "chat", "haiku", "1.000000", 1000, 100, 0, 8000, "ok");
        call("2026-12-16T10:00:00Z", U1, "chat", "haiku", "1.000000", 1000, 100, 0, 10000, "ok");
        call("2026-12-16T11:00:00Z", U1, "meal-analysis", "haiku", "0.500000", 3000, 300, 1000, 6000, "ok");
        call("2026-12-16T12:00:00Z", U2, "meal-analysis", "sonnet", "1.500000", 3000, 300, 0, 9000, "ok");
        call("2026-12-10T12:00:00Z", U2, "weekly-review", "sonnet", "2.000000", 2000, 200, 0, 12000, "ok");
        call("2026-12-05T12:00:00Z", U2, "food-translate", "haiku", "0.500000", 500, 50, 0, null, "ok");
        call("2026-11-30T12:00:00Z", U2, "chat", "haiku", "9.000000", 500, 50, 0, 1, "ok");     // mes anterior
        call("2026-12-17T10:30:00Z", U2, "chat", "haiku", "0", 0, 0, 0, 500, "over_daily");
        jdbc.update("INSERT INTO fuel_llm.llm_user_limit (user_id, monthly_usd, daily_calls, blocked) VALUES (?, 10, 5, true)", U2);
    }

    @Test
    void exigeTokenYRangoValido() throws Exception {
        mvc.perform(get("/api/v1/costs")).andExpect(status().isUnauthorized());
        costs("1y").andExpect(status().isBadRequest());
    }

    @Test
    void baseVaciaDevuelveCerosYSinMediaInventada() throws Exception {
        costs("7d").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.spentMonthUsd").value(0))
                .andExpect(jsonPath("$.kpis.avgAnalysisUsd").doesNotExist())
                .andExpect(jsonPath("$.byModel").isEmpty())
                .andExpect(jsonPath("$.byUser").isEmpty())
                .andExpect(jsonPath("$.kpis.globalCapUsd").value(25.0));
    }

    @Test
    void gastoDelMesYPrevisionConElRitmoDeLosUltimos7Dias() throws Exception {
        seed();
        // mes: 1+1+0,5+1,5+2+0,5 = 6,5 (el de noviembre no cuenta). Últimos 7 días (11-17): 1+1+0,5+1,5 = 4 → 4/7 por día × 14 días = 8 → 14,5
        costs("7d").andExpect(jsonPath("$.kpis.spentMonthUsd").value(6.5))
                .andExpect(jsonPath("$.kpis.forecastMonthUsd").value(14.5))
                .andExpect(jsonPath("$.caps.globalSpentUsd").value(6.5));
    }

    @Test
    void costeMedioPorAnalisisYReparto() throws Exception {
        seed();
        costs("7d").andExpect(jsonPath("$.kpis.avgAnalysisUsd").value(1.0))
                .andExpect(jsonPath("$.kpis.avgAnalysisByModel[?(@.model=='haiku')].costUsd").value(0.5))
                .andExpect(jsonPath("$.kpis.avgAnalysisByModel[?(@.model=='sonnet')].costUsd").value(1.5));
    }

    @Test
    void cacheYTokensDeEntrada() throws Exception {
        seed();
        costs("7d").andExpect(jsonPath("$.kpis.inputTokens").value(10500))
                .andExpect(jsonPath("$.kpis.cacheReadTokens").value(1000));
    }

    @Test
    void gastoPorModeloSoloConLlamadasCorrectas() throws Exception {
        seed();
        costs("7d").andExpect(jsonPath("$.byModel[0].model").value("sonnet"))
                .andExpect(jsonPath("$.byModel[0].costUsd").value(3.5))
                .andExpect(jsonPath("$.byModel[0].calls").value(2))
                .andExpect(jsonPath("$.byModel[1].model").value("haiku"))
                .andExpect(jsonPath("$.byModel[1].calls").value(4));
    }

    @Test
    void costeDiarioPorAccionConLasTresMayoresYOtras() throws Exception {
        seed();
        String json = costs("7d").andReturn().getResponse().getContentAsString();
        JsonNode d = new ObjectMapper().readTree(json).get("daily");
        assertThat(d.get("labels")).hasSize(7);
        assertThat(d.get("costUsd").get("chat").get(6).asDouble()).isEqualTo(1.0);          // 17/12
        assertThat(d.get("costUsd").get("chat").get(5).asDouble()).isEqualTo(1.0);          // 16/12
        assertThat(d.get("costUsd").get("meal-analysis").get(5).asDouble()).isEqualTo(2.0);
        assertThat(d.get("costUsd").has("otras")).isFalse();                                  // food-translate (día 5) queda fuera de 7 días
        String thirty = costs("30d").andReturn().getResponse().getContentAsString();
        JsonNode d30 = new ObjectMapper().readTree(thirty).get("daily");
        assertThat(d30.get("costUsd").has("otras")).isTrue();                                 // 4 acciones: la de menor gasto va a «otras»
        assertThat(d30.get("costUsd").size()).isEqualTo(4);
    }

    @Test
    void costePorAccionConMediaYLatencia() throws Exception {
        seed();
        costs("7d").andExpect(jsonPath("$.byAction[0].action").value("chat"))   // empata a 2,0 con weekly-review: desempata el nombre
                .andExpect(jsonPath("$.byAction[1].action").value("meal-analysis"))
                .andExpect(jsonPath("$.byAction[2].action").value("weekly-review"))
                .andExpect(jsonPath("$.byAction[?(@.action=='chat')].calls").value(3))      // incluye la rechazada por tope
                .andExpect(jsonPath("$.byAction[?(@.action=='chat')].avgLatencyMs").value(9000))
                .andExpect(jsonPath("$.byAction[?(@.action=='food-translate')].avgLatencyMs").value(org.hamcrest.Matchers.contains((Object) null)));
    }

    @Test
    void usuariosConTopePropioPorDefectoYBloqueoSinDarElCorreo() throws Exception {
        seed();
        costs("7d").andExpect(jsonPath("$.byUser.length()").value(2))
                .andExpect(jsonPath("$.byUser[0].user").value("bbbbbbbb"))
                .andExpect(jsonPath("$.byUser[0].userId").value(org.hamcrest.Matchers.startsWith("bbbbbbbb")))
                .andExpect(jsonPath("$.byUser[0].monthUsd").value(4.0))
                .andExpect(jsonPath("$.byUser[0].capUsd").value(10.0))
                .andExpect(jsonPath("$.byUser[0].dailyCap").value(5))
                .andExpect(jsonPath("$.byUser[0].blocked").value(true))
                .andExpect(jsonPath("$.byUser[0].callsToday").value(1))
                .andExpect(jsonPath("$.byUser[1].user").value("aaaaaaaa"))
                .andExpect(jsonPath("$.byUser[1].capUsd").value(3.0))
                .andExpect(jsonPath("$.byUser[1].dailyCap").value(60))
                .andExpect(jsonPath("$.byUser[1].blocked").value(false))
                .andExpect(jsonPath("$.caps.maxCallsToday").value(1));
    }

    @Test
    void topesPorAccionMuestranLoQueLlevaElUsuarioQueMasLaUsaHoy() throws Exception {
        seed();
        jdbc.update("INSERT INTO fuel_llm.llm_action (key, daily_per_user, enabled) VALUES ('chat', 5, true), "
                + "('meal-analysis', 20, true), ('weekly-review', null, true), ('apagada', 3, false)");
        // hoy: U1 chat ok (1) y U2 chat rechazada por tope (no cuenta, igual que en el llm-manager)
        call("2026-12-17T11:00:00Z", U1, "chat", "haiku", "0", 0, 0, 0, 1, "ok");
        call("2026-12-17T11:01:00Z", U1, "chat", "haiku", "0", 0, 0, 0, 1, "error");
        costs("7d").andExpect(jsonPath("$.actionCaps.length()").value(2))
                .andExpect(jsonPath("$.actionCaps[0].action").value("chat"))
                .andExpect(jsonPath("$.actionCaps[0].dailyCap").value(5))
                .andExpect(jsonPath("$.actionCaps[0].maxCallsToday").value(3))
                .andExpect(jsonPath("$.actionCaps[1].action").value("meal-analysis"))
                .andExpect(jsonPath("$.actionCaps[1].maxCallsToday").value(0));
        mvc.perform(get("/api/v1/now").with(jwt())).andExpect(jsonPath("$.actionCaps[0].maxCallsToday").value(3));
    }

    @Test
    void semanaEnCursoFrenteALaAnteriorYTopeLeidoDeLaBase() throws Exception {
        seed();
        // 17-12-2026 es jueves: la semana empieza el lunes 14 (4 $: 1+1+0,5+1,5) y la anterior es la del 7 al 13 (2 $: el del día 10)
        costs("7d").andExpect(jsonPath("$.kpis.spentWeekUsd").value(4.0))
                .andExpect(jsonPath("$.kpis.spentPrevWeekUsd").value(2.0))
                .andExpect(jsonPath("$.kpis.capReachedOn").doesNotExist());   // 25 $ no se alcanzan este mes al ritmo actual
        jdbc.update("UPDATE fuel_llm.llm_limits SET global_monthly_usd = 8, default_monthly_usd = 7, default_daily_calls = 9");
        // quedan 1,5 $ y el ritmo es 4/7 $ al día: 2,6 días → 3 días → 20 de diciembre
        costs("7d").andExpect(jsonPath("$.kpis.capReachedOn").value("2026-12-20"))
                .andExpect(jsonPath("$.kpis.globalCapUsd").value(8.0))
                .andExpect(jsonPath("$.caps.defaultDailyCalls").value(9))
                .andExpect(jsonPath("$.byUser[1].capUsd").value(7.0))         // U1 sin tope propio: el de por defecto de la base
                .andExpect(jsonPath("$.byUser[1].dailyCap").value(9));
        jdbc.update("UPDATE fuel_llm.llm_limits SET global_monthly_usd = 6");
        costs("7d").andExpect(jsonPath("$.kpis.capReachedOn").value("2026-12-17"));   // ya pasado (6,5 > 6)
    }
}
