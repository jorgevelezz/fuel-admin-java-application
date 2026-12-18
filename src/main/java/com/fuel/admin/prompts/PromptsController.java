package com.fuel.admin.prompts;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.now.Range;
import com.fuel.admin.prompts.PromptsDtos.PromptsResponse;

@RestController
@RequestMapping("/api/v1/prompts")
public class PromptsController {

    private final PromptsService prompts;
    private final com.fuel.admin.config.ShortCache cache;

    public PromptsController(PromptsService prompts, com.fuel.admin.config.ShortCache cache) {
        this.cache = cache;
        this.prompts = prompts;
    }

    @GetMapping
    public PromptsResponse prompts(@RequestParam(defaultValue = "7d") String range) {
        return cache.get("prompts:" + range, () -> prompts.prompts(Range.parse(range)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRange() {
    }
}
