package com.fuel.admin.invites;

import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import com.fuel.admin.config.AdminProperties;

/**
 * Camino del panel hacia fuel-api para invitaciones ({@code /api/v1/service/invites}, con {@code X-Admin-Key}).
 * El panel sigue sin escribir en la base: las altas pasan por las validaciones del propio backend de Fuel.
 */
@Component
public class FuelApiClient {

    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    private final RestClient http;
    private final boolean configured;

    public FuelApiClient(AdminProperties props) {
        this.configured = props.apiUrl() != null && !props.apiUrl().isBlank() && props.apiAdminKey() != null
                && !props.apiAdminKey().isBlank();
        this.http = configured
                ? RestClient.builder().baseUrl(props.apiUrl().replaceAll("/+$", "") + "/api/v1/service/invites")
                        .defaultHeader("X-Admin-Key", props.apiAdminKey()).build()
                : null;
    }

    public boolean configured() {
        return configured;
    }

    public List<Map<String, Object>> list() {
        return call(() -> http.get().retrieve().body(LIST));
    }

    public List<Map<String, Object>> create(Map<String, Object> body) {
        return call(() -> http.post().body(body).retrieve().body(LIST));
    }

    public Map<String, Object> revoke(String code) {
        return call(() -> http.delete().uri("/{code}", code).retrieve().body(MAP));
    }

    private <T> T call(java.util.function.Supplier<T> request) {
        if (!configured) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El panel aún no está conectado a fuel-api para gestionar invitaciones");
        }
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().is4xxClientError() && e.getStatusCode().value() != 401 && e.getStatusCode().value() != 403) {
                throw new ResponseStatusException(e.getStatusCode(), "fuel-api no ha aceptado la petición");
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "fuel-api no ha aceptado la clave del panel");
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No se ha podido hablar con fuel-api");
        }
    }
}
