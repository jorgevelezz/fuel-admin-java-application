package com.fuel.admin.workouts;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.fuel.admin.config.ShortCache;
import com.fuel.admin.now.Range;
import com.fuel.admin.workouts.WorkoutsDtos.UserWorkouts;
import com.fuel.admin.workouts.WorkoutsDtos.WorkoutsResponse;

/** Solo lectura: entrenos agregados (pestaña Entrenos) y por persona (ficha de usuario). */
@RestController
@RequestMapping("/api/v1")
public class WorkoutsController {

    private final WorkoutsService service;
    private final ShortCache cache;

    public WorkoutsController(WorkoutsService service, ShortCache cache) {
        this.service = service;
        this.cache = cache;
    }

    @GetMapping("/workouts")
    public WorkoutsResponse workouts(@RequestParam(defaultValue = "30d") String range) {
        Range r = Range.parse(range);
        return cache.get("workouts:" + r.code(), () -> service.workouts(r));
    }

    @GetMapping("/users/{id}/workouts")
    public UserWorkouts user(@PathVariable UUID id) {
        return service.user(id);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<java.util.Map<String, String>> reason(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(java.util.Map.of("message", e.getReason() == null ? "Error" : e.getReason()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRequest() {
    }
}
