package com.fuel.admin.insights;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.config.ShortCache;
import com.fuel.admin.insights.InsightsDtos.AlertsResponse;
import com.fuel.admin.insights.InsightsDtos.InfraResponse;
import com.fuel.admin.insights.InsightsDtos.QualityResponse;
import com.fuel.admin.insights.InsightsDtos.RetentionResponse;
import com.fuel.admin.now.Range;

@RestController
@RequestMapping("/api/v1")
public class InsightsController {

    private final InsightsService insights;
    private final ShortCache cache;

    public InsightsController(InsightsService insights, ShortCache cache) {
        this.insights = insights;
        this.cache = cache;
    }

    @GetMapping("/retention")
    public RetentionResponse retention() {
        return cache.get("retention", insights::retention);
    }

    @GetMapping("/quality")
    public QualityResponse quality(@RequestParam(defaultValue = "7d") String range) {
        return cache.get("quality:" + range, () -> insights.quality(Range.parse(range)));
    }

    @GetMapping("/alerts")
    public AlertsResponse alerts() {
        return cache.get("alerts", insights::alerts);
    }

    @GetMapping("/infra")
    public InfraResponse infra() {
        return cache.get("infra", insights::infra);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRange() {
    }
}
