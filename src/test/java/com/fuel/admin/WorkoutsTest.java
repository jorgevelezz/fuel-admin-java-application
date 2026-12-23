package com.fuel.admin;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** «Hoy» es el jueves 17-12-2026 (Madrid); la semana actual empieza el lunes 14-12. */
@IntegrationTest
class WorkoutsTest {

    private static final UUID A = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");   // constante, 3 semanas seguidas
    private static final UUID B = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");   // retomando
    private static final UUID C = UUID.fromString("cccccccc-0000-0000-0000-000000000003");   // sin entrenos
    private static final UUID D = UUID.fromString("dddddddd-0000-0000-0000-000000000004");   // borrada

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private void workout(UUID user, String date, String type, String intensity, Integer min, Integer kcal, String kcalSource, String source) {
        jdbc.update("INSERT INTO fuel_api.workout (id, user_id, date, type, intensity, duration_min, kcal, kcal_source, source, note, exercises, lifts) "
                + "VALUES (?,?,?::date,?,?,?,?,?,?, 'NOTA-SECRETA', '[{\"name\":\"EJERCICIO-SECRETO\"}]'::jsonb, '[{\"kg\":123456}]'::jsonb)",
                UUID.randomUUID(), user, date, type, intensity, min, kcal, kcalSource, source);
    }

    private void seed() {
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, role, status, created_at) VALUES "
                + "(?, 'jorge@gmail.com', 'admin', 'active', '2026-12-01T10:00:00Z'), (?, 'otra@fuel.test', 'user', 'active', '2026-12-02T10:00:00Z'), "
                + "(?, 'sin@fuel.test', 'user', 'active', '2026-12-03T10:00:00Z')", A, B, C);
        jdbc.update("UPDATE fuel_api.app_user SET display_name = 'Jorge' WHERE id = ?", A);
        jdbc.update("INSERT INTO fuel_api.app_user (id, email, status, deleted_at) VALUES (?, 'borrada@fuel.test', 'deleted', now())", D);
        // A: semana actual (14-12): 2 (17 y 15); semana anterior (7-12): 2; hace dos semanas (30-11): 1
        workout(A, "2026-12-17", "fuerza", "media", 60, 310, "estimate", "hevy");
        workout(A, "2026-12-15", "muay", "alta", 90, 520, "watch", "manual");
        workout(A, "2026-12-09", "fuerza", "media", 62, 290, "estimate", "hevy");
        workout(A, "2026-12-08", "correr", "suave", null, null, null, "manual");
        workout(A, "2026-12-01", "fuerza", "media", 58, 280, "estimate", "hevy");
        // B: un entreno hace 8 días (semana anterior): sin racha
        workout(B, "2026-12-09", "fuerza", null, 45, null, null, "hevy");
        // Borrado (soft) y de cuenta borrada: no cuentan
        workout(A, "2026-12-16", "fuerza", "alta", 30, 100, "estimate", "hevy");
        jdbc.update("UPDATE fuel_api.workout SET deleted_at = now() WHERE date = '2026-12-16'");
        workout(D, "2026-12-16", "fuerza", "alta", 30, 100, "estimate", "hevy");
    }

    private org.springframework.test.web.servlet.ResultActions all(String range) throws Exception {
        return mvc.perform(get("/api/v1/workouts").param("range", range).with(jwt()));
    }

    @Test
    void exigeTokenYRangoValido() throws Exception {
        mvc.perform(get("/api/v1/workouts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/users/" + A + "/workouts")).andExpect(status().isUnauthorized());
        all("1y").andExpect(status().isBadRequest());
    }

    @Test
    void baseVaciaDevuelveCerosSinRomper() throws Exception {
        all("30d").andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.workouts7d").value(0))
                .andExpect(jsonPath("$.kpis.avgDurationMin").doesNotExist())
                .andExpect(jsonPath("$.weeks.length()").value(8))
                .andExpect(jsonPath("$.people.length()").value(0))
                .andExpect(jsonPath("$.routines.available").value(false));
    }

    @Test
    void tarjetasSemanasTiposIntensidadYOrigen() throws Exception {
        seed();
        all("30d")
                .andExpect(jsonPath("$.kpis.workouts7d").value(2))          // 11-12 a 17-12: A el 15 y el 17 (B el 9 queda fuera)
                .andExpect(jsonPath("$.kpis.workoutsPrev7d").value(3))      // 4-12 a 10-12: A el 8 y el 9, B el 9
                .andExpect(jsonPath("$.kpis.trainers7d").value(1))
                .andExpect(jsonPath("$.kpis.accounts").value(3))
                .andExpect(jsonPath("$.kpis.avgDurationMin").value(63))     // (60+90+62+58+45)/5 = 63
                .andExpect(jsonPath("$.kpis.highlight").value("Semana más tranquila: cada entreno suma 🙌"))
                .andExpect(jsonPath("$.weeks.length()").value(8))
                .andExpect(jsonPath("$.weeks[7].weekStart").value("2026-12-14"))
                .andExpect(jsonPath("$.weeks[7].total").value(2))
                .andExpect(jsonPath("$.weeks[7].fuerza").value(1))
                .andExpect(jsonPath("$.weeks[7].muay").value(1))
                .andExpect(jsonPath("$.weeks[7].otros").value(0))
                .andExpect(jsonPath("$.weeks[6].total").value(3))           // 7-12: A el 8 y el 9, B el 9
                .andExpect(jsonPath("$.weeks[6].otros").value(1))
                .andExpect(jsonPath("$.weeks[5].total").value(1))
                .andExpect(jsonPath("$.types.fuerza").value(4))
                .andExpect(jsonPath("$.types.muay").value(1))
                .andExpect(jsonPath("$.types.otros").value(1))
                .andExpect(jsonPath("$.intensity.alta").value(1))
                .andExpect(jsonPath("$.intensity.media").value(3))
                .andExpect(jsonPath("$.intensity.suave").value(1))
                .andExpect(jsonPath("$.intensity.sinDato").value(1))
                .andExpect(jsonPath("$.origin.bySource.hevy").value(4))
                .andExpect(jsonPath("$.origin.bySource.manual").value(2))
                .andExpect(jsonPath("$.origin.kcalReal").value(1))
                .andExpect(jsonPath("$.origin.total").value(6));
        all("7d").andExpect(jsonPath("$.origin.total").value(2));
    }

    @Test
    void personasConRachaEstadoYCorreoEnmascarado() throws Exception {
        seed();
        all("7d").andExpect(jsonPath("$.people.length()").value(3))         // la cuenta borrada no aparece
                .andExpect(jsonPath("$.people[0].name").value("Jorge"))
                .andExpect(jsonPath("$.people[0].email").value("j***@…"))
                .andExpect(jsonPath("$.people[0].workouts7d").value(2))
                .andExpect(jsonPath("$.people[0].workouts30d").value(5))
                .andExpect(jsonPath("$.people[0].streakWeeks").value(3))
                .andExpect(jsonPath("$.people[0].lastWorkout").value("2026-12-17"))
                .andExpect(jsonPath("$.people[0].status").value("constante"))
                .andExpect(jsonPath("$.people[1].status").value("retomando"))
                .andExpect(jsonPath("$.people[1].streakWeeks").value(1))
                .andExpect(jsonPath("$.people[2].status").value("sin_entrenos"))
                .andExpect(jsonPath("$.people[2].lastWorkout").doesNotExist());
    }

    @Test
    void nuncaSaleNingunEjercicioPesoNiNotaNiCorreoCompleto() throws Exception {
        seed();
        String[] secretos = { "NOTA-SECRETA", "EJERCICIO-SECRETO", "123456", "gmail", "otra@fuel", "exercises", "lifts", "note" };
        for (String body : new String[] {
                all("30d").andReturn().getResponse().getContentAsString(),
                mvc.perform(get("/api/v1/users/" + A + "/workouts").with(jwt())).andReturn().getResponse().getContentAsString() }) {
            for (String s : secretos) {
                org.junit.jupiter.api.Assertions.assertFalse(body.contains(s), "no debería aparecer: " + s);
            }
        }
    }

    @Test
    void fichaDeUnaPersona() throws Exception {
        seed();
        mvc.perform(get("/api/v1/users/" + A + "/workouts").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("j***@…"))
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.workouts7d").value(2))
                .andExpect(jsonPath("$.thisWeek").value(2))
                .andExpect(jsonPath("$.workouts30d").value(5))
                .andExpect(jsonPath("$.streakWeeks").value(3))
                .andExpect(jsonPath("$.avgDurationMin").value(68))          // (60+90+62+58)/4 = 67,5
                .andExpect(jsonPath("$.types.fuerza").value(3))
                .andExpect(jsonPath("$.types.muay").value(1))
                .andExpect(jsonPath("$.types.otros").value(1))
                .andExpect(jsonPath("$.topIntensity").value("media"))
                .andExpect(jsonPath("$.topSource").value("hevy"))
                .andExpect(jsonPath("$.highlight").value("2 esta semana · ¡cada entreno suma! 🙌"))
                .andExpect(jsonPath("$.weeks.length()").value(8))
                .andExpect(jsonPath("$.weeks[7].total").value(2))
                .andExpect(jsonPath("$.recent.length()").value(5))
                .andExpect(jsonPath("$.recent[0].date").value("2026-12-17"))
                .andExpect(jsonPath("$.recent[0].type").value("fuerza"))
                .andExpect(jsonPath("$.recent[0].durationMin").value(60))
                .andExpect(jsonPath("$.recent[0].kcal").value(310))
                .andExpect(jsonPath("$.recent[0].kcalReal").value(false))
                .andExpect(jsonPath("$.recent[1].kcalReal").value(true))
                .andExpect(jsonPath("$.recent[3].durationMin").doesNotExist());
        mvc.perform(get("/api/v1/users/" + C + "/workouts").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.recent.length()").value(0))
                .andExpect(jsonPath("$.streakWeeks").value(0))
                .andExpect(jsonPath("$.highlight").value(Matchers.containsString("retomar")));
        mvc.perform(get("/api/v1/users/" + D + "/workouts").with(jwt())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/users/no-es-un-uuid/workouts").with(jwt())).andExpect(status().isBadRequest());
    }

    @Test
    void laRachaNoSeRompeAMitadDeSemana() {
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 14);   // lunes, aún sin entrenos
        java.util.Set<java.time.LocalDate> weeks = java.util.Set.of(java.time.LocalDate.of(2026, 12, 7), java.time.LocalDate.of(2026, 11, 30));
        org.junit.jupiter.api.Assertions.assertEquals(2, com.fuel.admin.workouts.WorkoutsService.streak(weeks, today));
    }
}
