package com.fuel.admin.foods;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.fuel.admin.foods.FoodsDtos.FoodsResponse;
import com.fuel.admin.invites.FuelApiClient;

@RestController
@RequestMapping("/api/v1/foods")
public class FoodsController {

    private final FoodsService foods;
    private final com.fuel.admin.config.ShortCache cache;
    private final FuelApiClient api;

    public FoodsController(FoodsService foods, com.fuel.admin.config.ShortCache cache, FuelApiClient api) {
        this.cache = cache;
        this.foods = foods;
        this.api = api;
    }

    @GetMapping
    public FoodsResponse foods() {
        return cache.get("foods", () -> foods.foods());
    }

    /** Ingredientes sin catálogo, vía fuel-api con la clave de servicio (paginado). */
    @GetMapping("/not-found")
    public Map<String, Object> notFound(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        if (!api.configured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El panel aún no está conectado a fuel-api");
        }
        return api.notFoundFoods(Math.max(0, page), Math.max(1, Math.min(size, 200)));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> reason(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", e.getReason() == null ? "Error" : e.getReason()));
    }
}
