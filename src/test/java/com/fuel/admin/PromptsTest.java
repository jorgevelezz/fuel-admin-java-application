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
import org.springframework.test.web.servlet.ResultActions;

/** «Hoy» en los tests es el 17-12-2026 (Madrid). */
@IntegrationTest
class PromptsTest {

    private static final UUID U1 = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private void call(String at, String action, Integer version, String model, String cost, int in, int cache, Integer lat, String status) {
        jdbc.update("INSERT INTO fuel_llm.llm_call (id, user_id, action_key, prompt_version, model_name, cost_usd, input_tokens, "
                + "cache_read_tokens, latency_ms, status, created_at) VALUES (?,?,?,?,?,?::numeric,?,?,?,?,?::timestamptz)",
                UUID.randomUUID(), U1, action, version, model, cost, in, cache, lat, status, at);
    }

    private void seed() {
        jdbc.update("INSERT INTO fuel_llm.llm_model VALUES ('haiku','claude-haiku-5-5'), ('sonnet','claude-sonnet-5-5')");
        jdbc.update("INSERT INTO fuel_llm.llm_action (key, model_id, fallback_model_id, escalate_model_id, escalate_field, escalate_values, "
                + "max_tokens, effort, daily_per_user, system_job) VALUES "
                + "('meal-analysis','haiku','haiku','sonnet','confianza','{baja}',8000,'medium',30,false), "
                + "('chat','haiku',null,null,null,null,6000,'medium',60,false)");
        jdbc.update("INSERT INTO fuel_llm.llm_action (key, enabled, max_tokens) VALUES ('apagada', false, 100)");
        jdbc.update("INSERT INTO fuel_llm.llm_prompt (action_key, version, active, created_at) VALUES "
                + "('chat',1,false,'2026-12-01T00:00:00Z'), ('chat',2,true,'2026-12-10T00:00:00Z'), ('meal-analysis',1,true,'2026-12-02T00:00:00Z')");
        call("2026-12-17T10:00:00Z", "chat", 2, "claude-haiku-5-5", "0.30", 1000, 0, 8000, "ok");
        call("2026-12-16T10:00:00Z", "chat", 2, "claude-haiku-5-5", "0.10", 1000, 1000, 10000, "ok");
        call("2026-12-16T11:00:00Z", "chat", 1, "claude-haiku-5-5", "0.05", 500, 0, 2000, "error");
        call("2026-12-16T12:00:00Z", "meal-analysis", 1, "claude-haiku-5-5", "0.01", 1000, 0, 8000, "ok");
        call("2026-12-16T12:05:00Z", "meal-analysis", 1, "claude-haiku-5-5", "0.01", 1000, 0, 8000, "escalated");
        call("2026-12-16T12:05:30Z", "meal-analysis", 1, "claude-sonnet-5-5", "0.54", 1000, 0, 9000, "ok");
        call("2026-12-01T12:00:00Z", "chat", 2, "claude-haiku-5-5", "9", 1000, 0, 1, "ok");   // fuera de 7 días
    }

    private ResultActions prompts(String range) throws Exception {
        return mvc.perform(get("/api/v1/prompts").param("range", range).with(jwt()));
    }

    @Test
    void exigeTokenYRangoValido() throws Exception {
        mvc.perform(get("/api/v1/prompts")).andExpect(status().isUnauthorized());
        prompts("1y").andExpect(status().isBadRequest());
    }

    @Test
    void baseVaciaNoRompeNiInventaNada() throws Exception {
        prompts("7d").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.enabledActions").value(0))
                .andExpect(jsonPath("$.kpis.sonnetCallsPct").value(0))
                .andExpect(jsonPath("$.byVersion.length()").value(0))
                .andExpect(jsonPath("$.spendByVersion.length()").value(0))
                .andExpect(jsonPath("$.escalation.escalated").value(0));
    }

    @Test
    void rendimientoPorVersionConActivaCosteLatenciaYErrores() throws Exception {
        seed();
        prompts("7d").andExpect(status().isOk())
                .andExpect(jsonPath("$.byVersion.length()").value(4))
                // chat v2 (activa) haiku: 2 llamadas, 0,40 $, latencia media 9 s, sin errores
                .andExpect(jsonPath("$.byVersion[?(@.action=='chat' && @.version==2)].active").value(true))
                .andExpect(jsonPath("$.byVersion[?(@.action=='chat' && @.version==2)].calls").value(2))
                .andExpect(jsonPath("$.byVersion[?(@.action=='chat' && @.version==2)].costUsd").value(0.4))
                .andExpect(jsonPath("$.byVersion[?(@.action=='chat' && @.version==2)].avgLatencyMs").value(9000))
                .andExpect(jsonPath("$.byVersion[?(@.action=='chat' && @.version==2)].errors").value(0))
                // chat v1 no es la activa y tuvo 1 error
                .andExpect(jsonPath("$.byVersion[?(@.action=='chat' && @.version==1)].active").value(false))
                .andExpect(jsonPath("$.byVersion[?(@.action=='chat' && @.version==1)].errors").value(1));
    }

    @Test
    void sonnetCachéYGastoPorVersion() throws Exception {
        seed();
        // 6 llamadas en 7 días: 1 con Sonnet (17 %) y 0,54 de 1,01 $ (53 %); caché 1000 de 5500+1000
        prompts("7d").andExpect(jsonPath("$.kpis.sonnetCalls").value(1))
                .andExpect(jsonPath("$.kpis.sonnetCallsPct").value(17))
                .andExpect(jsonPath("$.kpis.sonnetCostPct").value(53))
                .andExpect(jsonPath("$.kpis.inputTokens").value(5500))
                .andExpect(jsonPath("$.kpis.cacheReadTokens").value(1000))
                .andExpect(jsonPath("$.kpis.enabledActions").value(2))
                .andExpect(jsonPath("$.kpis.totalVersions").value(3))
                .andExpect(jsonPath("$.kpis.escalatingActions").value(1))
                .andExpect(jsonPath("$.spendByVersion[0].label").value("meal-analysis v1"))
                .andExpect(jsonPath("$.spendByVersion[0].costUsd").value(0.56))
                .andExpect(jsonPath("$.spendByVersion[1].label").value("chat v2"));
        prompts("30d").andExpect(jsonPath("$.kpis.sonnetCostPct").value(5));   // el 1 de dic suma 9 $ más
    }

    @Test
    void configuracionDeAccionesEscaladoYVersiones() throws Exception {
        seed();
        prompts("7d").andExpect(jsonPath("$.actions.length()").value(2))   // la desactivada no sale
                .andExpect(jsonPath("$.actions[0].action").value("chat"))
                .andExpect(jsonPath("$.actions[0].escalateModel").doesNotExist())
                .andExpect(jsonPath("$.actions[1].model").value("claude-haiku-5-5"))
                .andExpect(jsonPath("$.actions[1].escalateModel").value("claude-sonnet-5-5"))
                .andExpect(jsonPath("$.actions[1].escalateWhen").value("confianza = baja"))
                .andExpect(jsonPath("$.actions[1].fallbackModel").value("claude-haiku-5-5"))
                .andExpect(jsonPath("$.actions[1].dailyPerUser").value(30))
                .andExpect(jsonPath("$.escalation.resolvedCheap").value(1))
                .andExpect(jsonPath("$.escalation.escalated").value(1))
                .andExpect(jsonPath("$.escalation.escalatedModelCostUsd").value(0.54))
                .andExpect(jsonPath("$.versions[0].action").value("chat"))
                .andExpect(jsonPath("$.versions[0].activeVersion").value(2))
                .andExpect(jsonPath("$.versions[0].versions").value(2))
                .andExpect(jsonPath("$.versions[0].activeCreatedAt").value("2026-12-10T00:00:00Z"))
                // nunca el texto de los prompts
                .andExpect(jsonPath("$.versions[0].systemPrompt").doesNotExist());
    }
}
