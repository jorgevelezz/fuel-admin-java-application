package com.fuel.admin.feedback;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.config.ShortCache;
import com.fuel.admin.feedback.FeedbackDtos.FeedbackPage;

@RestController
@RequestMapping("/api/v1/feedback")
public class FeedbackController {

    public record StatusChange(@jakarta.validation.constraints.NotBlank String status) {
    }

    private final FeedbackService feedback;
    private final ShortCache cache;
    private final com.fuel.admin.invites.FuelApiClient api;

    public FeedbackController(FeedbackService feedback, ShortCache cache, com.fuel.admin.invites.FuelApiClient api) {
        this.feedback = feedback;
        this.cache = cache;
        this.api = api;
    }

    /** Cambia el estado (nuevo, visto, hecho, descartado) a través de fuel-api: el panel no escribe en la base. */
    @org.springframework.web.bind.annotation.PutMapping("/{id}/status")
    public java.util.Map<String, Object> status(@org.springframework.web.bind.annotation.PathVariable java.util.UUID id,
            @jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody StatusChange in) {
        if (!api.configured()) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "El panel aún no está conectado a fuel-api");
        }
        java.util.Map<String, Object> done = api.setFeedbackStatus(id.toString(), in.status());
        cache.clear();
        return done;
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    org.springframework.http.ResponseEntity<java.util.Map<String, String>> reason(org.springframework.web.server.ResponseStatusException e) {
        return org.springframework.http.ResponseEntity.status(e.getStatusCode())
                .body(java.util.Map.of("message", e.getReason() == null ? "Error" : e.getReason()));
    }

    @GetMapping
    public FeedbackPage list(@RequestParam(required = false) String kind, @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        int p = Math.max(0, page);
        int s = Math.max(1, Math.min(size, 100));
        return cache.get("feedback:" + kind + ":" + status + ":" + p + ":" + s, () -> feedback.list(kind, status, p, s));
    }
}
