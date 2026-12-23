package com.fuel.admin.invites;

import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
                ? RestClient.builder().baseUrl(props.apiUrl().replaceAll("/+$", "") + "/api/v1/service")
                        .defaultHeader("X-Admin-Key", props.apiAdminKey()).build()
                : null;
    }

    public boolean configured() {
        return configured;
    }

    public List<Map<String, Object>> list() {
        return call(() -> http.get().uri("/invites").retrieve().body(LIST));
    }

    public List<Map<String, Object>> create(Map<String, Object> body) {
        return call(() -> http.post().uri("/invites").body(body).retrieve().body(LIST));
    }

    /** Ingredientes que el análisis no encontró en el catálogo (name, times, firstSeen, lastSeen + page, size, total). */
    public Map<String, Object> notFoundFoods(int page, int size) {
        return call(() -> http.get().uri("/foods/not-found?page={p}&size={s}", page, size).retrieve().body(MAP));
    }

    /** Bloquea o devuelve el acceso a la app de una cuenta (fuel-api cierra sus sesiones al bloquear). */
    public Map<String, Object> setAccountBlocked(String userId, boolean blocked) {
        return call(() -> http.put().uri("/users/{id}/block", userId).body(Map.of("blocked", blocked)).retrieve().body(MAP));
    }

    public Map<String, Object> setFeedbackStatus(String id, String status) {
        return call(() -> http.put().uri("/feedback/{id}/status", id).body(Map.of("status", status)).retrieve().body(MAP));
    }

    public Map<String, Object> revoke(String code) {
        return call(() -> http.delete().uri("/invites/{code}", code).retrieve().body(MAP));
    }

    /**
     * Pasa una petición tal cual a fuel-api (con la clave del panel) y devuelve su respuesta con su estado y su JSON
     * ({@code {status, code, message}} en los errores), para que la pantalla pueda mostrar el motivo exacto.
     * Solo se rechaza (502) lo que fuel-api no acepte por la clave; la clave no llega nunca al navegador.
     */
    public ResponseEntity<String> forward(HttpMethod method, String path, java.util.Map<String, String> query, Object body) {
        if (!configured) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El panel aún no está conectado a fuel-api: en cuanto lo esté, podrás importar y traducir desde aquí");
        }
        try {
            var spec = http.method(method).uri(b -> {
                b.path(path);
                if (query != null) query.forEach((k, v) -> {
                    if (v != null && !v.isBlank()) b.queryParam(k, "{" + k + "}");
                });
                return b.build(query == null ? java.util.Map.of() : query);
            });
            if (body != null) spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
            return spec.exchange((req, res) -> {
                int code = res.getStatusCode().value();
                String text = new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                if (code == 401 || code == 403) {
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "fuel-api no ha aceptado la clave del panel");
                }
                return ResponseEntity.status(code).contentType(MediaType.APPLICATION_JSON).body(text);
            });
        } catch (ResponseStatusException e) {
            throw e;
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No se ha podido hablar con fuel-api");
        }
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
