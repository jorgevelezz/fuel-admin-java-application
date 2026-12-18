package com.fuel.admin.foods;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.foods.FoodsDtos.FoodsResponse;

@RestController
@RequestMapping("/api/v1/foods")
public class FoodsController {

    private final FoodsService foods;
    private final com.fuel.admin.config.ShortCache cache;

    public FoodsController(FoodsService foods, com.fuel.admin.config.ShortCache cache) {
        this.cache = cache;
        this.foods = foods;
    }

    @GetMapping
    public FoodsResponse foods() {
        return cache.get("foods", () -> foods.foods());
    }
}
