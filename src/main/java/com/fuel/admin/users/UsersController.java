package com.fuel.admin.users;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.now.Range;
import com.fuel.admin.users.UsersDtos.UsersResponse;

@RestController
@RequestMapping("/api/v1/users")
public class UsersController {

    private final UsersService users;
    private final com.fuel.admin.config.ShortCache cache;

    private final UserDetailService detail;
    private final com.fuel.admin.invites.FuelApiClient api;

    public UsersController(UsersService users, com.fuel.admin.config.ShortCache cache, UserDetailService detail,
            com.fuel.admin.invites.FuelApiClient api) {
        this.api = api;
        this.detail = detail;
        this.cache = cache;
        this.users = users;
    }

    @GetMapping
    public UsersResponse users(@RequestParam(defaultValue = "7d") String range) {
        return cache.get("users:" + range, () -> users.users(Range.parse(range)));
    }

    @GetMapping("/{id}")
    public com.fuel.admin.users.UserDetailDtos.UserDetail detail(@org.springframework.web.bind.annotation.PathVariable java.util.UUID id) {
        return detail.detail(id);
    }

    public record AccountChange(@jakarta.validation.constraints.NotNull Boolean blocked) {
    }

    /** Bloquear o devolver el acceso a la app; pasa por fuel-api (cierra sus sesiones). El panel no escribe en la base. */
    @org.springframework.web.bind.annotation.PutMapping("/{id}/account")
    public java.util.Map<String, Object> account(org.springframework.security.core.Authentication auth,
            @org.springframework.web.bind.annotation.PathVariable java.util.UUID id,
            @jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody AccountChange in) {
        if (!api.configured()) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El panel aún no está conectado a fuel-api");
        }
        java.util.Map<String, Object> done = api.setAccountBlocked(id.toString(), in.blocked());
        cache.clear();
        org.slf4j.LoggerFactory.getLogger(UsersController.class).info("Panel: {} {} la cuenta {}", auth.getName(),
                in.blocked() ? "bloquea" : "desbloquea", id);
        return done;
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    org.springframework.http.ResponseEntity<java.util.Map<String, String>> reason(org.springframework.web.server.ResponseStatusException e) {
        return org.springframework.http.ResponseEntity.status(e.getStatusCode())
                .body(java.util.Map.of("message", e.getReason() == null ? "Error" : e.getReason()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRange() {
    }
}
