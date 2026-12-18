package com.fuel.admin;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fuel.admin.invites.FuelApiClient;

/** fuel-api se simula: el panel solo le pasa las órdenes y nunca escribe en la base. */
@IntegrationTest
class InvitesTest {

    @Autowired MockMvc mvc;
    @MockitoBean FuelApiClient api;

    @Test
    void needsLogin() throws Exception {
        mvc.perform(get("/api/v1/invites")).andExpect(status().isUnauthorized());
    }

    @Test
    void notConnectedShowsAnEmptyListInsteadOfFailing() throws Exception {
        when(api.configured()).thenReturn(false);
        mvc.perform(get("/api/v1/invites").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.connected").value(false)).andExpect(jsonPath("$.invites").isEmpty());
    }

    @Test
    void listCreateAndRevokeGoThroughFuelApi() throws Exception {
        when(api.configured()).thenReturn(true);
        when(api.list()).thenReturn(List.of(Map.of("code", "FUEL-AAAAAA", "role", "tester", "usedCount", 0, "maxUses", 1)));
        when(api.create(anyMap())).thenReturn(List.of(Map.of("code", "FUEL-BBBBBB", "role", "user")));
        mvc.perform(get("/api/v1/invites").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.invites[0].code").value("FUEL-AAAAAA"));
        mvc.perform(post("/api/v1/invites").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"count\":1,\"maxUses\":1,\"expiresInDays\":7,\"role\":\"user\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.invites[0].code").value("FUEL-BBBBBB"));
        verify(api).create(Map.of("count", 1, "maxUses", 1, "expiresInDays", 7, "role", "user"));
        mvc.perform(delete("/api/v1/invites/FUEL-BBBBBB").with(jwt())).andExpect(status().isOk());
        verify(api).revoke("FUEL-BBBBBB");
    }

    @Test
    void adminRoleAndOutOfRangeValuesAreRefused() throws Exception {
        when(api.configured()).thenReturn(true);
        for (String body : List.of("{\"count\":1,\"maxUses\":1,\"expiresInDays\":7,\"role\":\"admin\"}",
                "{\"count\":1,\"maxUses\":1,\"expiresInDays\":400,\"role\":\"user\"}",
                "{\"count\":99,\"maxUses\":1,\"expiresInDays\":7,\"role\":\"user\"}")) {
            mvc.perform(post("/api/v1/invites").with(jwt()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }
}
