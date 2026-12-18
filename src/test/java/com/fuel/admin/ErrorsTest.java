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

/** «Hoy» en los tests es el 17-12-2026 (Madrid); ver TestClockConfig. */
@IntegrationTest
class ErrorsTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private void req(String at, String status, String code, String action, String requestId) {
        jdbc.update("INSERT INTO fuel_api.ai_request (id, action, status, error_code, request_id, created_at) "
                + "VALUES (?,?,?,?,?,?::timestamptz)", UUID.randomUUID(), action, status, code, requestId, at);
    }

    private ResultActions errors(String range) throws Exception {
        return mvc.perform(get("/api/v1/errors").param("range", range).with(jwt()));
    }

    private void seed() {
        req("2026-12-17T10:00:00Z", "ok", null, "chat", "r0");
        req("2026-12-16T10:00:00Z", "error", "AI_WAKING", "chat", "r1");
        req("2026-12-16T11:00:00Z", "error", "AI_WAKING", "chat", "r2");
        req("2026-12-12T10:00:00Z", "error", "PROVIDER_ERROR", "chat", "r3");
        req("2026-12-12T10:01:00Z", "error", null, "meal-analysis", "r4");
        req("2026-12-12T10:02:00Z", "rejected_quota", "QUOTA", "chat", "r5");   // no es un error de IA
        req("2026-11-01T10:00:00Z", "error", "AI_ERROR", "chat", "viejo");       // fuera del periodo
        jdbc.update("INSERT INTO fuel_api.feedback (id, kind, status) VALUES (?,'bug','nuevo'),(?,'idea','nuevo'),(?,'bug','visto')",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        jdbc.update("INSERT INTO fuel_api.barcode_miss (barcode, resolved_at) VALUES ('1', null),('2', now())");
        UUID u = UUID.randomUUID();
        jdbc.update("INSERT INTO fuel_api.meal_analysis (id, user_id, mode, rounds, created_at) VALUES (?,?,'plato',3,'2026-12-16T10:00:00Z'),(?,?,'plato',1,'2026-12-16T10:00:00Z')",
                UUID.randomUUID(), u, UUID.randomUUID(), u);
        jdbc.update("INSERT INTO fuel_llm.llm_call (id, action_key, latency_ms, status, created_at) VALUES "
                + "(?,'chat',8000,'ok','2026-12-16T10:00:00Z'),(?,'chat',10000,'ok','2026-12-16T10:00:00Z'),"
                + "(?,'weekly-review',12000,'ok','2026-12-16T10:00:00Z'),(?,'chat',99000,'error','2026-12-16T10:00:00Z')",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    }

    @Test
    void exigeTokenYRangoValido() throws Exception {
        mvc.perform(get("/api/v1/errors")).andExpect(status().isUnauthorized());
        errors("1y").andExpect(status().isBadRequest());
    }

    @Test
    void baseVaciaDevuelveCeros() throws Exception {
        errors("7d").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.errors").value(0))
                .andExpect(jsonPath("$.kpis.lastError").doesNotExist())
                .andExpect(jsonPath("$.byCode").isEmpty())
                .andExpect(jsonPath("$.recent").isEmpty())
                .andExpect(jsonPath("$.inbox.unresolvedBarcodes").value(0));
    }

    @Test
    void kpisCuentanSoloErroresDelPeriodo() throws Exception {
        seed();
        errors("7d").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.errors").value(4))
                .andExpect(jsonPath("$.kpis.requests").value(6))
                .andExpect(jsonPath("$.kpis.providerRejected").value(1))
                .andExpect(jsonPath("$.kpis.lastError.code").value("AI_WAKING"))
                .andExpect(jsonPath("$.kpis.lastProviderRejected").value("2026-12-12T10:00:00Z"));
        errors("today").andExpect(jsonPath("$.kpis.errors").value(0));
    }

    @Test
    void erroresPorCodigoOrdenadosYSinCodigoAgrupado() throws Exception {
        seed();
        errors("7d")
                .andExpect(jsonPath("$.byCode[0].code").value("AI_WAKING"))
                .andExpect(jsonPath("$.byCode[0].count").value(2))
                .andExpect(jsonPath("$.byCode.length()").value(3))
                .andExpect(jsonPath("$.byCode[?(@.code=='SIN_CODIGO')].count").value(1));
    }

    @Test
    void erroresPorDiaAlineadosConLasEtiquetas() throws Exception {
        seed();
        String json = errors("7d").andReturn().getResponse().getContentAsString();
        JsonNode by = new ObjectMapper().readTree(json).get("byDay");
        assertThat(by.get("labels")).hasSize(7);
        assertThat(by.get("labels").get(6).asText()).isEqualTo("17/12");
        assertThat(by.get("counts").get("AI_WAKING").get(5).asLong()).isEqualTo(2);        // 16/12
        assertThat(by.get("counts").get("PROVIDER_ERROR").get(1).asLong()).isEqualTo(1);   // 12/12
        assertThat(by.get("counts").get("AI_WAKING").get(6).asLong()).isZero();
    }

    @Test
    void recientesLlevanRequestIdYNuncaTexto() throws Exception {
        seed();
        errors("7d")
                .andExpect(jsonPath("$.recent.length()").value(5))   // incluye el de noviembre: son los últimos de todo el histórico
                .andExpect(jsonPath("$.recent[0].requestId").value("r2"))
                .andExpect(jsonPath("$.recent[0].action").value("chat"))
                .andExpect(jsonPath("$.recent[0].message").doesNotExist());
    }

    @Test
    void latenciaPorAccionSoloConLlamadasCorrectas() throws Exception {
        seed();
        errors("7d")
                .andExpect(jsonPath("$.latencyByAction[0].action").value("weekly-review"))
                .andExpect(jsonPath("$.latencyByAction[0].avgMs").value(12000))
                .andExpect(jsonPath("$.latencyByAction[1].action").value("chat"))
                .andExpect(jsonPath("$.latencyByAction[1].avgMs").value(9000));
    }

    @Test
    void bandejaCuentaComentariosNuevosCodigosSinResolverYAnalisisLargos() throws Exception {
        seed();
        errors("7d")
                .andExpect(jsonPath("$.inbox.newFeedback").value(2))
                .andExpect(jsonPath("$.inbox.newFeedbackByKind.bug").value(1))
                .andExpect(jsonPath("$.inbox.newFeedbackByKind.idea").value(1))
                .andExpect(jsonPath("$.inbox.unresolvedBarcodes").value(1))
                .andExpect(jsonPath("$.inbox.manyRoundsAnalyses").value(1));
    }

    @Test
    void accionPausadaEsAvisoDeMantenimientoYNoSumaComoError() throws Exception {
        req("2026-12-16T10:00:00Z", "error", "ACTION_DISABLED", "chat", "m1");
        req("2026-12-16T11:00:00Z", "error", "ACTION_DISABLED", "chat", "m2");
        req("2026-12-16T12:00:00Z", "error", "AI_WAKING", "chat", "m3");
        errors("7d").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.errors").value(1))
                .andExpect(jsonPath("$.maintenance").value(2))
                .andExpect(jsonPath("$.byCode.length()").value(1))
                .andExpect(jsonPath("$.recent.length()").value(1));
    }

    @Test
    void cadaDatoDeLaBandejaSeAbreConSuDetalle() throws Exception {
        UUID u = UUID.randomUUID(), a = UUID.randomUUID();
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, display_name) VALUES (?, 'ana@fuel.test', 'Ana')", u);
        jdbc.update("INSERT INTO fuel_api.meal_analysis (id, user_id, mode, rounds, created_at) VALUES (?,?,'etiqueta',4,'2026-12-16T10:00:00Z'),(?,?,'plato',1,'2026-12-16T10:00:00Z')",
                a, u, UUID.randomUUID(), u);
        jdbc.update("INSERT INTO fuel_api.meal (id, user_id, date, analysis_id) VALUES (?,?,'2026-12-16',?)", UUID.randomUUID(), u, a);
        jdbc.update("INSERT INTO fuel_api.barcode_miss (barcode, reason, times, off_name) VALUES ('8410', 'sin_kcal', 3, 'Galletas'),('8411', 'no_existe', 1, null),('8412', 'no_existe', 9, null)");
        jdbc.update("UPDATE fuel_api.barcode_miss SET resolved_at = now() WHERE barcode = '8412'");
        req("2026-12-16T10:00:00Z", "error", "AI_WAKING", "chat", "r1");
        jdbc.update("UPDATE fuel_api.ai_request SET user_id = ? WHERE request_id = 'r1'", u);

        mvc.perform(get("/api/v1/errors/rounds").param("range", "7d").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(a.toString()))
                .andExpect(jsonPath("$[0].userId").value(u.toString()))
                .andExpect(jsonPath("$[0].user").value("Ana"))
                .andExpect(jsonPath("$[0].mode").value("etiqueta"))
                .andExpect(jsonPath("$[0].rounds").value(4))
                .andExpect(jsonPath("$[0].saved").value(true));
        mvc.perform(get("/api/v1/errors/barcodes").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].barcode").value("8410"))
                .andExpect(jsonPath("$[0].reason").value("sin_kcal"))
                .andExpect(jsonPath("$[0].offName").value("Galletas"));
        errors("7d").andExpect(jsonPath("$.recent[0].userId").value(u.toString())).andExpect(jsonPath("$.recent[0].user").value("Ana"));
        mvc.perform(get("/api/v1/errors/barcodes")).andExpect(status().isUnauthorized());
    }
}
