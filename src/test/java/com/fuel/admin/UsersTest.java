package com.fuel.admin;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
class UsersTest {

    private static final UUID A = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");   // admin, con todo
    private static final UUID B = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");   // usa poco
    private static final UUID C = UUID.fromString("cccccccc-0000-0000-0000-000000000003");   // sin uso
    private static final UUID D = UUID.fromString("dddddddd-0000-0000-0000-000000000004");   // borrada

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private void meal(UUID user, String date, String source) {
        jdbc.update("INSERT INTO fuel_api.meal (id, user_id, date, source) VALUES (?,?,?::date,?)", UUID.randomUUID(), user, date, source);
    }

    private void seed() {
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, role, status, last_login_at, created_at) VALUES "
                + "(?, 'jorge@gmail.com', 'admin', 'active', '2026-12-17T10:00:00Z', '2026-12-11T10:00:00Z'), "
                + "(?, 'otra@fuel.test', 'user', 'active', '2026-12-16T10:00:00Z', '2026-12-12T10:00:00Z'), "
                + "(?, 'sin@fuel.test', 'user', 'active', '2026-11-01T10:00:00Z', '2026-11-01T10:00:00Z')", A, B, C);
        jdbc.update("UPDATE fuel_api.app_user SET display_name = 'Jorge' WHERE id = ?", A);
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, status, deleted_at) VALUES (?, 'borrada@fuel.test', 'deleted', now())", D);
        for (String d : new String[] {"2026-12-13", "2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17"}) {
            meal(A, d, d.endsWith("17") ? "ai_photo" : "manual");
        }
        meal(B, "2026-12-16", "ai_text");
        meal(D, "2026-12-16", "manual");     // la cuenta borrada no cuenta
        jdbc.update("INSERT INTO fuel_api.goal (user_id, goal, valid_to) VALUES (?, 'def', null), (?, 'vol', null), (?, 'man', '2026-12-01')", A, B, C);
        jdbc.update("INSERT INTO fuel_api.invite_code VALUES ('X1', 5, 1, null), ('X2', 1, 1, null), ('X3', 1, 0, '2026-12-01T00:00:00Z')");
        UUID conv = UUID.randomUUID();
        jdbc.update("INSERT INTO fuel_api.chat_conversation VALUES (?, ?)", conv, A);
        jdbc.update("INSERT INTO fuel_api.chat_message (conversation_id, role) VALUES (?, 'user'), (?, 'assistant')", conv, conv);
        jdbc.update("INSERT INTO fuel_api.saved_dish (user_id) VALUES (?)", A);
        jdbc.update("INSERT INTO fuel_api.workout (id, user_id, date) VALUES (?, ?, '2026-12-16')", UUID.randomUUID(), A);
        jdbc.update("INSERT INTO fuel_api.weight_entry (user_id, date) VALUES (?, '2026-12-16')", A);
        jdbc.update("INSERT INTO fuel_api.feedback (id, kind, status) VALUES (?, 'bug', 'nuevo'), (?, 'idea', 'leido')", UUID.randomUUID(), UUID.randomUUID());
        jdbc.update("INSERT INTO fuel_llm.llm_call (id, user_id, action_key, cost_usd, status, created_at) VALUES "
                + "(?, ?, 'chat', 0.30, 'ok', '2026-12-17T10:00:00Z'), (?, ?, 'chat', 0.10, 'ok', '2026-12-16T10:00:00Z')",
                UUID.randomUUID(), A, UUID.randomUUID(), B);
        jdbc.update("INSERT INTO fuel_llm.llm_user_limit (user_id, blocked) VALUES (?, true)", B);
    }

    private ResultActions users(String range) throws Exception {
        return mvc.perform(get("/api/v1/users").param("range", range).with(jwt()));
    }

    @Test
    void exigeTokenYRangoValido() throws Exception {
        mvc.perform(get("/api/v1/users")).andExpect(status().isUnauthorized());
        users("1y").andExpect(status().isBadRequest());
    }

    @Test
    void baseVaciaDevuelveCerosSinRomper() throws Exception {
        users("7d").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.accounts").value(0))
                .andExpect(jsonPath("$.users.length()").value(0))
                .andExpect(jsonPath("$.series.labels.length()").value(7))
                .andExpect(jsonPath("$.ai.avgPerUserUsd").value(0));
    }

    @Test
    void tarjetasCuentasActivosAltasEInvitaciones() throws Exception {
        seed();
        users("7d").andExpect(jsonPath("$.kpis.accounts").value(3))     // la borrada no cuenta
                .andExpect(jsonPath("$.kpis.active").value(3))
                .andExpect(jsonPath("$.kpis.deleted").value(1))
                .andExpect(jsonPath("$.kpis.admins").value(1))
                .andExpect(jsonPath("$.kpis.active7d").value(2))        // A y B; C no ha hecho nada
                .andExpect(jsonPath("$.kpis.signups30d").value(3))
                .andExpect(jsonPath("$.kpis.regulars").value(1))        // solo A registra 5 días distintos
                .andExpect(jsonPath("$.kpis.invitesTotal").value(3))
                .andExpect(jsonPath("$.kpis.invitesFree").value(1))
                .andExpect(jsonPath("$.kpis.trainers7d").value(1))      // solo A entrenó (16-12)
                .andExpect(jsonPath("$.kpis.workouts7d").value(1));    // X1 con hueco; X2 usado; X3 caducado
    }

    @Test
    void serieDiariaObjetivosEmbudoYFunciones() throws Exception {
        seed();
        users("7d").andExpect(jsonPath("$.series.labels[6]").value("17/12"))
                .andExpect(jsonPath("$.series.active[6]").value(1))     // el 17 solo A
                .andExpect(jsonPath("$.series.active[5]").value(2))     // el 16 A y B
                .andExpect(jsonPath("$.series.signups[0]").value(1))     // 11/12: alta de A
                .andExpect(jsonPath("$.series.signups[1]").value(1))     // 12/12: alta de B
                .andExpect(jsonPath("$.goals.deficit").value(1))
                .andExpect(jsonPath("$.goals.volume").value(1))
                .andExpect(jsonPath("$.goals.maintenance").value(0))    // el de C ya no está vigente
                .andExpect(jsonPath("$.funnel.signedUp").value(3))
                .andExpect(jsonPath("$.funnel.loggedMeal").value(2))
                .andExpect(jsonPath("$.funnel.usedCoach").value(1))
                .andExpect(jsonPath("$.funnel.fiveDays").value(1))
                .andExpect(jsonPath("$.features.chat").value(1))
                .andExpect(jsonPath("$.features.workouts").value(1))
                .andExpect(jsonPath("$.features.savedDishes").value(1))
                .andExpect(jsonPath("$.features.fastingOrPlan").value(0))
                .andExpect(jsonPath("$.mealsBySource.manual").value(5))
                .andExpect(jsonPath("$.mealsBySource.ai_text").value(1));
        users("30d").andExpect(jsonPath("$.series.labels.length()").value(30));
    }

    @Test
    void iaDelTotalSaludDeDatosYFilasSinDatosPersonales() throws Exception {
        seed();
        users("7d").andExpect(jsonPath("$.ai.spentMonthUsd").value(0.4))
                .andExpect(jsonPath("$.ai.globalCapUsd").value(25.0))
                .andExpect(jsonPath("$.ai.usersWithAi").value(2))
                .andExpect(jsonPath("$.ai.usersBlocked").value(1))
                .andExpect(jsonPath("$.ai.avgPerUserUsd").value(0.2))
                .andExpect(jsonPath("$.health.withWeight7d").value(1))
                .andExpect(jsonPath("$.health.withoutGoal").value(1))   // C
                .andExpect(jsonPath("$.health.inactive7d").value(1))
                .andExpect(jsonPath("$.health.unreadFeedback").value(1))
                .andExpect(jsonPath("$.users.length()").value(3))
                .andExpect(jsonPath("$.users[0].email").value("j***@…"))
                .andExpect(jsonPath("$.users[0].name").value("Jorge"))
                .andExpect(jsonPath("$.users[0].goal").value("def"))
                .andExpect(jsonPath("$.users[0].meals7d").value(5))
                .andExpect(jsonPath("$.users[0].workouts7d").value(1))
                .andExpect(jsonPath("$.users[1].workouts7d").value(0))
                .andExpect(jsonPath("$.users[0].status").value("ok"))
                .andExpect(jsonPath("$.users[1].status").value("bloqueado"))
                .andExpect(jsonPath("$.users[2].status").value("sin uso"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("gmail"))));
    }

    @Test
    void fichaDeUnaPersonaConRecuentosYTopes() throws Exception {
        seed();
        mvc.perform(get("/api/v1/users/" + A).with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("j***@…"))
                .andExpect(jsonPath("$.activity.chatMessages").value(2))
                .andExpect(jsonPath("$.activity.workouts").value(1))
                .andExpect(jsonPath("$.ai.callsMonth").value(1))
                .andExpect(jsonPath("$.ai.blocked").value(false))
                .andExpect(jsonPath("$.ai.dailyCap").value(60))
                .andExpect(jsonPath("$.ai.ownCaps").value(false));
        mvc.perform(get("/api/v1/users/" + B).with(jwt())).andExpect(jsonPath("$.ai.blocked").value(true));
        mvc.perform(get("/api/v1/users/" + D).with(jwt())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/users/no-es-un-uuid").with(jwt())).andExpect(status().isBadRequest());
    }
}
