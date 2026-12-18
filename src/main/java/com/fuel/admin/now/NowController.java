package com.fuel.admin.now;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.now.NowDtos.NowResponse;

@RestController
@RequestMapping("/api/v1/now")
public class NowController {

    private final NowService now;
    private final com.fuel.admin.config.ShortCache cache;

    public NowController(NowService now, com.fuel.admin.config.ShortCache cache) {
        this.cache = cache;
        this.now = now;
    }

    @GetMapping
    public NowResponse now(@RequestParam(defaultValue = "today") String range) {
        return cache.get("now:" + range, () -> now.now(Range.parse(range)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRange() {
    }
}
