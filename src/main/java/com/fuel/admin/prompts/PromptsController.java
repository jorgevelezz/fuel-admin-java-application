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

    public PromptsController(PromptsService prompts) {
        this.prompts = prompts;
    }

    @GetMapping
    public PromptsResponse prompts(@RequestParam(defaultValue = "7d") String range) {
        return prompts.prompts(Range.parse(range));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRange() {
    }
}
