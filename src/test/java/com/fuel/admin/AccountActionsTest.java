package com.fuel.admin;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import com.fuel.admin.invites.FuelApiClient;

/** Bloquear cuentas y cambiar el estado de comentarios: el panel solo se lo pide a fuel-api. */
@IntegrationTest
class AccountActionsTest {

    @Autowired MockMvc mvc;
    @MockitoBean FuelApiClient api;

    private final UUID id = UUID.randomUUID();

    @Test
    void needLogin() throws Exception {
        mvc.perform(put("/api/v1/users/" + id + "/account").contentType(MediaType.APPLICATION_JSON).content("{\"blocked\":true}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/feedback/" + id + "/status").contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"hecho\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void blockAndUnblockGoThroughFuelApi() throws Exception {
        when(api.configured()).thenReturn(true);
        when(api.setAccountBlocked(id.toString(), true)).thenReturn(Map.of("status", "blocked"));
        mvc.perform(put("/api/v1/users/" + id + "/account").with(jwt()).contentType(MediaType.APPLICATION_JSON).content("{\"blocked\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("blocked"));
        verify(api).setAccountBlocked(id.toString(), true);
    }

    @Test
    void anAdminRefusalShowsItsReasonAndNotConnectedDoesNotTouchFuelApi() throws Exception {
        when(api.configured()).thenReturn(true);
        when(api.setAccountBlocked(id.toString(), true)).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Un admin no se bloquea"));
        mvc.perform(put("/api/v1/users/" + id + "/account").with(jwt()).contentType(MediaType.APPLICATION_JSON).content("{\"blocked\":true}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("Un admin no se bloquea"));
        when(api.configured()).thenReturn(false);
        mvc.perform(put("/api/v1/feedback/" + id + "/status").with(jwt()).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"hecho\"}"))
                .andExpect(status().isServiceUnavailable());
        verify(api, never()).setFeedbackStatus(id.toString(), "hecho");
    }

    @Test
    void commentStatusGoesThroughFuelApi() throws Exception {
        when(api.configured()).thenReturn(true);
        when(api.setFeedbackStatus(id.toString(), "visto")).thenReturn(Map.of("status", "visto"));
        mvc.perform(put("/api/v1/feedback/" + id + "/status").with(jwt()).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"visto\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("visto"));
    }
}
