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
class FeedbackTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private void seed() {
        UUID u = UUID.randomUUID();
        jdbc.update("DELETE FROM fuel_api.feedback");
        jdbc.update("INSERT INTO fuel_api.app_user (id, email) VALUES (?, 'ana@fuel.test')", u);
        jdbc.update("INSERT INTO fuel_api.feedback (id, user_id, kind, message, screen, app_version, device, status, created_at) VALUES "
                + "(?, ?, 'idea', 'Me gustaría ver mis recetas', 'Hoy', '1.2.0', 'iPhone', 'nuevo', '2026-12-17T10:00:00Z'), "
                + "(?, null, 'bug', 'El botón no responde', 'Peso', '1.2.0', 'Android', 'visto', '2026-12-16T10:00:00Z')",
                UUID.randomUUID(), u, UUID.randomUUID());
    }

    @Test
    void listsCommentsNewestFirstWithMaskedEmailAndCountsByStatus() throws Exception {
        seed();
        mvc.perform(get("/api/v1/feedback")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/feedback").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].message").value("Me gustaría ver mis recetas"))
                .andExpect(jsonPath("$.items[0].user").value("a***@…"))
                .andExpect(jsonPath("$.items[1].user").doesNotExist())
                .andExpect(jsonPath("$.byStatus.nuevo").value(1)).andExpect(jsonPath("$.byStatus.visto").value(1))
                .andExpect(jsonPath("$.byStatus.hecho").value(0));
    }

    @Test
    void filtersByKindAndStatusAndIgnoresUnknownValues() throws Exception {
        seed();
        mvc.perform(get("/api/v1/feedback?kind=bug").with(jwt())).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].device").value("Android"));
        mvc.perform(get("/api/v1/feedback?status=nuevo").with(jwt())).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/feedback?kind=zzz&page=-4&size=9999").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.size").value(100));
    }
}
