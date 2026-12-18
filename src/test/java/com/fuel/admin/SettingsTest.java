package com.fuel.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fuel.admin.settings.LlmAdminClient;

/** «Hoy» en los tests es el 17-12-2026. fuel-llm se simula: el panel nunca escribe en la base. */
@IntegrationTest
class SettingsTest {

    private static final String USER = "bbbbbbbb-0000-0000-0000-000000000002";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean LlmAdminClient llm;

    private void seed() {
        jdbc.update("INSERT INTO fuel_llm.llm_model (id, model_name, input_usd_mtok, output_usd_mtok, cache_read_usd_mtok) VALUES "
                + "('haiku','claude-haiku-5-5',1,5,0.1), ('sonnet','claude-sonnet-5-5',3,15,0.3)");
        jdbc.update("INSERT INTO fuel_llm.llm_action (key, model_id, fallback_model_id, max_tokens, effort, daily_per_user, system_job) VALUES "
                + "('chat','haiku',null,6000,'medium',60,false), ('food-translate','haiku','sonnet',12000,'low',null,true)");
        jdbc.update("INSERT INTO fuel_llm.llm_prompt (action_key, version, active, note) VALUES ('chat',1,false,'antigua'), ('chat',2,true,'Tono motivador')");
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, last_login_at) VALUES (gen_random_uuid(), 'a@fuel.test', '2026-12-16T10:00:00Z'), "
                + "(gen_random_uuid(), 'b@fuel.test', '2026-10-01T10:00:00Z')");
        jdbc.update("INSERT INTO fuel_api.invite_code VALUES ('X1', 5, 1, null), ('X2', 1, 1, null)");
        jdbc.update("INSERT INTO fuel_llm.llm_user_limit (user_id, blocked) VALUES (?::uuid, true)", USER);
    }

    private ResultActions send(String path, String json) throws Exception {
        return mvc.perform(put("/api/v1/settings" + path).with(jwt()).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void exigeToken() throws Exception {
        mvc.perform(get("/api/v1/settings")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/settings/limits").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
    }

    @Test
    void leeAccionesTopesPromptsModelosYAcceso() throws Exception {
        seed();
        when(llm.configured()).thenReturn(true);
        mvc.perform(get("/api/v1/settings").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.canEdit").value(true))
                .andExpect(jsonPath("$.actions.length()").value(2))
                .andExpect(jsonPath("$.actions[0].action").value("chat"))
                .andExpect(jsonPath("$.actions[0].model").value("claude-haiku-5-5"))
                .andExpect(jsonPath("$.actions[0].modelId").value("haiku"))
                .andExpect(jsonPath("$.models[0].id").value("haiku"))
                .andExpect(jsonPath("$.actions[0].dailyPerUser").value(60))
                .andExpect(jsonPath("$.actions[1].fallbackModel").value("claude-sonnet-5-5"))
                .andExpect(jsonPath("$.actions[1].dailyPerUser").isEmpty())
                .andExpect(jsonPath("$.limits.globalMonthlyUsd").value(25.0))
                .andExpect(jsonPath("$.limits.defaultDailyCalls").value(60))
                .andExpect(jsonPath("$.prompts[0].activeVersion").value(2))
                .andExpect(jsonPath("$.prompts[0].versions").value(2))
                .andExpect(jsonPath("$.prompts[0].note").value("Tono motivador"))
                .andExpect(jsonPath("$.models.length()").value(2))
                .andExpect(jsonPath("$.models[0].inputUsdMtok").value(1))
                .andExpect(jsonPath("$.access.inviteCodesActive").value(1))
                .andExpect(jsonPath("$.access.inviteUses").value(2))
                .andExpect(jsonPath("$.access.inviteCapacity").value(6))
                .andExpect(jsonPath("$.access.accounts").value(2))
                .andExpect(jsonPath("$.access.active30d").value(1))
                .andExpect(jsonPath("$.access.aiBlocked").value(1));
    }

    @Test
    void sinConexionConFuelLlmNoSePuedeEditarPeroSiLeer() throws Exception {
        seed();
        when(llm.configured()).thenReturn(false);
        mvc.perform(get("/api/v1/settings").with(jwt())).andExpect(jsonPath("$.canEdit").value(false));
    }

    @Test
    @SuppressWarnings("unchecked")
    void cambiarTopesVaAFuelLlmYDevuelveAntesYDespues() throws Exception {
        when(llm.putLimits(any())).thenReturn(Map.of("globalMonthlyUsd", 30, "defaultMonthlyUsd", 2.5, "defaultDailyCalls", 40));
        send("/limits", "{\"globalMonthlyUsd\":30,\"defaultMonthlyUsd\":2.5,\"defaultDailyCalls\":40}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.before.globalMonthlyUsd").value(25.0))
                .andExpect(jsonPath("$.after.defaultDailyCalls").value(40));
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(llm).putLimits(sent.capture());
        org.assertj.core.api.Assertions.assertThat(sent.getValue()).containsKeys("globalMonthlyUsd", "defaultMonthlyUsd", "defaultDailyCalls");
    }

    @Test
    void topesAbsurdosSeRechazanSinLlamarAFuelLlm() throws Exception {
        send("/limits", "{\"globalMonthlyUsd\":0,\"defaultMonthlyUsd\":2,\"defaultDailyCalls\":40}").andExpect(status().isBadRequest());
        send("/limits", "{\"globalMonthlyUsd\":30,\"defaultMonthlyUsd\":-1,\"defaultDailyCalls\":40}").andExpect(status().isBadRequest());
        send("/limits", "{\"globalMonthlyUsd\":30,\"defaultMonthlyUsd\":1}").andExpect(status().isBadRequest());
        verify(llm, never()).putLimits(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void cambiarUnaAccionConservaTodoLoDemas() throws Exception {
        Map<String, Object> current = new java.util.HashMap<>(Map.of("key", "chat", "description", "Coach", "modelId", "haiku", "maxTokens", 6000,
                "effort", "medium", "outputType", "json", "dailyPerUser", 60, "enabled", true, "activePromptVersion", 5));
        when(llm.actions()).thenReturn(List.of(current));
        when(llm.putAction(eq("chat"), any())).thenReturn(Map.of("dailyPerUser", 20, "enabled", true));
        send("/actions/chat", "{\"dailyPerUser\":20,\"enabled\":true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.before.dailyPerUser").value("60"))
                .andExpect(jsonPath("$.after.dailyPerUser").value("20"));
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(llm).putAction(eq("chat"), sent.capture());
        org.assertj.core.api.Assertions.assertThat(sent.getValue()).containsEntry("description", "Coach").containsEntry("modelId", "haiku")
                .containsEntry("dailyPerUser", 20).doesNotContainKeys("key", "activePromptVersion", "updatedAt");
    }

    @Test
    @SuppressWarnings("unchecked")
    void tambienSeCambiaModeloReservaEffortYTokensYSoloSiLlegan() throws Exception {
        Map<String, Object> current = new java.util.HashMap<>(Map.of("key", "chat", "description", "Coach", "modelId", "haiku",
                "fallbackModelId", "sonnet", "maxTokens", 6000, "effort", "medium", "dailyPerUser", 60, "enabled", true));
        when(llm.actions()).thenReturn(List.of(current));
        when(llm.putAction(eq("chat"), any())).thenReturn(Map.of("modelId", "sonnet", "maxTokens", 8000, "effort", "high", "enabled", true));
        send("/actions/chat", "{\"dailyPerUser\":60,\"enabled\":true,\"modelId\":\"sonnet\",\"fallbackModelId\":\"\",\"effort\":\"high\",\"maxTokens\":8000}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.before.modelId").value("haiku"))
                .andExpect(jsonPath("$.after.modelId").value("sonnet"))
                .andExpect(jsonPath("$.after.fallbackModelId").value("ninguna"));
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(llm).putAction(eq("chat"), sent.capture());
        org.assertj.core.api.Assertions.assertThat(sent.getValue()).containsEntry("modelId", "sonnet").containsEntry("fallbackModelId", null)
                .containsEntry("effort", "high").containsEntry("maxTokens", 8000).containsEntry("description", "Coach");
        send("/actions/chat", "{\"dailyPerUser\":60,\"enabled\":true,\"effort\":\"turbo\"}").andExpect(status().isBadRequest());
        send("/actions/chat", "{\"dailyPerUser\":60,\"enabled\":true,\"maxTokens\":10}").andExpect(status().isBadRequest());
    }

    @Test
    void accionDesconocidaEs404YSinTopeSeEnviaNull() throws Exception {
        when(llm.actions()).thenReturn(List.of(new java.util.HashMap<>(Map.of("key", "chat", "enabled", true))));
        send("/actions/otra", "{\"dailyPerUser\":20,\"enabled\":true}").andExpect(status().isNotFound());
        send("/actions/chat", "{\"dailyPerUser\":-3,\"enabled\":true}").andExpect(status().isBadRequest());
        send("/actions/chat", "{\"dailyPerUser\":20}").andExpect(status().isBadRequest());
    }

    @Test
    @SuppressWarnings("unchecked")
    void bloquearLaIaConservaLosTopesPropiosYUsarUnIdValido() throws Exception {
        when(llm.userLimit(USER)).thenReturn(Map.of("monthlyUsd", 1.5, "dailyCalls", 10, "blocked", false));
        when(llm.putUserLimit(eq(USER), any())).thenReturn(Map.of("blocked", true));
        send("/users/" + USER + "/block", "{\"blocked\":true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.before.blocked").value(false)).andExpect(jsonPath("$.after.blocked").value(true));
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(llm).putUserLimit(eq(USER), sent.capture());
        org.assertj.core.api.Assertions.assertThat(sent.getValue()).containsEntry("monthlyUsd", 1.5).containsEntry("dailyCalls", 10)
                .containsEntry("blocked", true);
        send("/users/no-es-un-uuid/block", "{\"blocked\":true}").andExpect(status().isBadRequest());
        verify(llm, never()).putUserLimit(eq("no-es-un-uuid"), any());
        org.assertj.core.api.Assertions.assertThat(UUID.fromString(USER)).isNotNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void topesPropiosDeUnaPersonaConservanSuPausa() throws Exception {
        when(llm.userLimit(USER)).thenReturn(Map.of("monthlyUsd", 1.5, "dailyCalls", 10, "blocked", true, "blockedReason", "Pausado desde el panel"));
        when(llm.putUserLimit(eq(USER), any())).thenReturn(Map.of("monthlyUsd", 2, "dailyCalls", 20));
        send("/users/" + USER + "/limits", "{\"monthlyUsd\":2,\"dailyCalls\":20}").andExpect(status().isOk());
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(llm).putUserLimit(eq(USER), sent.capture());
        org.assertj.core.api.Assertions.assertThat(sent.getValue()).containsEntry("blocked", true).containsEntry("dailyCalls", 20);
        send("/users/" + USER + "/limits", "{\"monthlyUsd\":-1}").andExpect(status().isBadRequest());
    }
}
