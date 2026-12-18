package com.fuel.admin.costs;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.costs.CostsDtos.CostsResponse;
import com.fuel.admin.now.Range;

@RestController
@RequestMapping("/api/v1/costs")
public class CostsController {

    private final CostsService costs;
    private final com.fuel.admin.config.ShortCache cache;

    public CostsController(CostsService costs, com.fuel.admin.config.ShortCache cache) {
        this.cache = cache;
        this.costs = costs;
    }

    @GetMapping
    public CostsResponse costs(@RequestParam(defaultValue = "7d") String range) {
        return cache.get("costs:" + range, () -> costs.costs(Range.parse(range)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRange() {
    }
}
