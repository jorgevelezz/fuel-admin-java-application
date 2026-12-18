package com.fuel.admin.errors;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.errors.ErrorsDtos.ErrorsResponse;
import com.fuel.admin.now.Range;

@RestController
@RequestMapping("/api/v1/errors")
public class ErrorsController {

    private final ErrorsService errors;
    private final com.fuel.admin.config.ShortCache cache;

    public ErrorsController(ErrorsService errors, com.fuel.admin.config.ShortCache cache) {
        this.cache = cache;
        this.errors = errors;
    }

    @GetMapping
    public ErrorsResponse errors(@RequestParam(defaultValue = "7d") String range) {
        return cache.get("errors:" + range, () -> errors.errors(Range.parse(range)));
    }

    @GetMapping("/rounds")
    public java.util.List<ErrorsDtos.RoundsItem> rounds(@RequestParam(defaultValue = "7d") String range) {
        return cache.get("errors-rounds:" + range, () -> errors.rounds(Range.parse(range)));
    }

    @GetMapping("/barcodes")
    public java.util.List<ErrorsDtos.BarcodeItem> barcodes() {
        return cache.get("errors-barcodes", errors::barcodes);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRange() {
    }
}
