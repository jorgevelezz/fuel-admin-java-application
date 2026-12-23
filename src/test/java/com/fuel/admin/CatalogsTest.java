package com.fuel.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fuel.admin.invites.FuelApiClient;

/** El panel solo hace de puente hacia fuel-api (que se simula): pasa el JSON tal cual y exige el JWT del panel. */
@IntegrationTest
class CatalogsTest {

    @Autowired MockMvc mvc;
    @MockitoBean FuelApiClient api;

    private static ResponseEntity<String> json(HttpStatus s, String body) {
        return ResponseEntity.status(s).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    @Test
    void everythingNeedsLogin() throws Exception {
        mvc.perform(get("/api/v1/catalogs/exercises/imports/sources")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/catalogs/exercises/translations/simulate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sourcesAndSimulationPassThrough() throws Exception {
        when(api.forward(eq(HttpMethod.GET), eq("/exercise-imports/sources"), any(), any()))
                .thenReturn(json(HttpStatus.OK, "[{\"id\":\"wger\",\"name\":\"wger\",\"exercises\":0}]"));
        mvc.perform(get("/api/v1/catalogs/exercises/imports/sources").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("wger"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "wger");
        body.put("limit", 10);
        body.put("withMedia", false);
        when(api.forward(HttpMethod.POST, "/exercise-imports/simulate", null, body))
                .thenReturn(json(HttpStatus.OK, "{\"new\":8,\"existing\":2}"));
        mvc.perform(post("/api/v1/catalogs/exercises/imports/simulate").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"source\":\"wger\",\"limit\":10,\"withMedia\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.new").value(8));
    }

    @Test
    void emptyLimitMeansAllAndStartKeepsTheAcceptedStatus() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "wger");
        body.put("limit", 0);
        body.put("withMedia", true);
        when(api.forward(HttpMethod.POST, "/exercise-imports", null, body)).thenReturn(json(HttpStatus.ACCEPTED, "{\"id\":\"x\"}"));
        mvc.perform(post("/api/v1/catalogs/exercises/imports").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"source\":\"wger\"}")).andExpect(status().isAccepted());
    }

    @Test
    void upstreamErrorsKeepTheirStatusAndMessage() throws Exception {
        when(api.forward(eq(HttpMethod.POST), eq("/exercise-translations"), any(), any()))
                .thenReturn(json(HttpStatus.BAD_REQUEST, "{\"status\":400,\"code\":\"budget\",\"message\":\"No cabe en el tope del mes\"}"));
        mvc.perform(post("/api/v1/catalogs/exercises/translations").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"lang\":\"es\",\"concurrency\":2}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("No cabe en el tope del mes"));
    }

    @Test
    void translationBodiesAreBuiltAndValidated() throws Exception {
        when(api.forward(eq(HttpMethod.POST), eq("/exercise-translations/simulate"), any(), any()))
                .thenReturn(json(HttpStatus.OK, "{\"pending\":3}"));
        mvc.perform(post("/api/v1/catalogs/exercises/translations/simulate").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isOk()).andExpect(content().json("{\"pending\":3}"));
        verify(api).forward(HttpMethod.POST, "/exercise-translations/simulate", null, Map.of("lang", "es"));
        for (String bad : new String[] { "{\"lang\":\"español\"}", "{\"lang\":\"es\",\"concurrency\":9}" }) {
            mvc.perform(post("/api/v1/catalogs/exercises/translations").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                    .content(bad)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void itemsFiltersAreForwardedAndCheckedAndEditNeedsText() throws Exception {
        when(api.forward(eq(HttpMethod.GET), eq("/exercise-translations/items"), any(), any()))
                .thenReturn(json(HttpStatus.OK, "{\"items\":[],\"page\":0,\"size\":30,\"total\":0}"));
        mvc.perform(get("/api/v1/catalogs/exercises/translations/items?field=name&reviewed=false&q=sentadilla").with(jwt()))
                .andExpect(status().isOk());
        verify(api).forward(HttpMethod.GET, "/exercise-translations/items",
                Map.of("lang", "es", "field", "name", "reviewed", "false", "q", "sentadilla", "page", "0", "size", "30"), null);
        mvc.perform(get("/api/v1/catalogs/exercises/translations/items?field=drop").with(jwt())).andExpect(status().isBadRequest());
        String id = "123e4567-e89b-12d3-a456-426614174000";
        mvc.perform(put("/api/v1/catalogs/exercises/translations/items/" + id).with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/catalogs/exercises/translations/items/no-es-un-id").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"Sentadilla\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void notConnectedExplainsItKindly() throws Exception {
        when(api.forward(any(), any(), any(), any())).thenThrow(new org.springframework.web.server.ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "El panel aún no está conectado a fuel-api"));
        mvc.perform(get("/api/v1/catalogs/exercises/imports").with(jwt())).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("El panel aún no está conectado a fuel-api"));
    }
}
