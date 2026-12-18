package com.fuel.admin.settings;

import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import com.fuel.admin.config.AdminProperties;

/**
 * Único camino de ESCRITURA del panel: el admin de fuel-llm ({@code /api/v1/admin}, con {@code X-Admin-Key}). El panel
 * no escribe nunca en la base; así los cambios pasan por las mismas validaciones y el mismo registro que el servicio.
 */
@Component
public class LlmAdminClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {
    };

    private final RestClient http;
    private final boolean configured;

    public LlmAdminClient(AdminProperties props) {
        this.configured = props.llmUrl() != null && !props.llmUrl().isBlank() && props.llmAdminKey() != null
                && !props.llmAdminKey().isBlank();
        this.http = configured
                ? RestClient.builder().baseUrl(props.llmUrl().replaceAll("/+$", "") + "/api/v1/admin")
                        .defaultHeader("X-Admin-Key", props.llmAdminKey()).build()
                : null;
    }

    public boolean configured() {
        return configured;
    }

    public List<Map<String, Object>> actions() {
        return call(() -> http.get().uri("/actions").retrieve().body(LIST));
    }

    public Map<String, Object> putAction(String key, Map<String, Object> body) {
        return call(() -> http.put().uri("/actions/{key}", key).body(body).retrieve().body(MAP));
    }

    public Map<String, Object> putLimits(Map<String, Object> body) {
        return call(() -> http.put().uri("/limits").body(body).retrieve().body(MAP));
    }

    public Map<String, Object> userLimit(String userId) {
        return call(() -> http.get().uri("/users/{id}/limit", userId).retrieve().body(MAP));
    }

    public Map<String, Object> putUserLimit(String userId, Map<String, Object> body) {
        return call(() -> http.put().uri("/users/{id}/limit", userId).body(body).retrieve().body(MAP));
    }

    /** Versiones de prompt de una acción, con su texto (la más nueva primero). */
    public List<Map<String, Object>> promptVersions(String key) {
        return call(() -> http.get().uri("/actions/{key}/prompts", key).retrieve().body(LIST));
    }

    public Map<String, Object> newPrompt(String key, Map<String, Object> body) {
        return call(() -> http.post().uri("/actions/{key}/prompts", key).body(body).retrieve().body(MAP));
    }

    public Map<String, Object> activatePrompt(String key, int version) {
        return call(() -> http.post().uri("/actions/{key}/prompts/{v}/activate", key, version).retrieve().body(MAP));
    }

    private <T> T call(java.util.function.Supplier<T> request) {
        if (!configured) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El panel aún no está conectado a fuel-llm para cambiar ajustes");
        }
        try {
            return request.get();
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "fuel-llm no ha aceptado el cambio");
        }
    }
}
