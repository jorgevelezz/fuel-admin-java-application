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

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PromptsController.class);
    private static final String KEY = "[a-z0-9-]{1,60}";

    private final PromptsService prompts;
    private final com.fuel.admin.config.ShortCache cache;
    private final com.fuel.admin.settings.LlmAdminClient llm;

    public PromptsController(PromptsService prompts, com.fuel.admin.config.ShortCache cache,
            com.fuel.admin.settings.LlmAdminClient llm) {
        this.cache = cache;
        this.prompts = prompts;
        this.llm = llm;
    }

    /** Nueva versión: textos obligatorios; nota para saber qué cambia. Con activate pasa a ser la activa al momento. */
    public record NewVersion(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 40000) String systemPrompt,
                             @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 40000) String userTemplate,
                             java.util.List<@jakarta.validation.constraints.Pattern(regexp = "\\w{1,40}") String> variables,
                             @jakarta.validation.constraints.Size(max = 300) String note, boolean activate) {
    }

    /** Las versiones de una acción con su texto, para leerlas y compararlas (pasa por fuel-llm). */
    @GetMapping("/{key}/versions")
    public java.util.List<java.util.Map<String, Object>> versions(
            @org.springframework.web.bind.annotation.PathVariable @jakarta.validation.constraints.Pattern(regexp = KEY) String key) {
        return llm.promptVersions(key);
    }

    @org.springframework.web.bind.annotation.PostMapping("/{key}/versions")
    public java.util.Map<String, Object> create(org.springframework.security.core.Authentication auth,
            @org.springframework.web.bind.annotation.PathVariable @jakarta.validation.constraints.Pattern(regexp = KEY) String key,
            @jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody NewVersion in) {
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("systemPrompt", in.systemPrompt());
        body.put("userTemplate", in.userTemplate());
        body.put("variables", in.variables() == null ? java.util.List.of() : in.variables());
        body.put("note", in.note());
        body.put("activate", in.activate());
        java.util.Map<String, Object> out = llm.newPrompt(key, body);
        cache.clear();
        log.info("PROMPTS {}: nueva versión de {} (activa: {})", auth.getName(), key, in.activate());
        return out;
    }

    @org.springframework.web.bind.annotation.PostMapping("/{key}/versions/{version}/activate")
    public java.util.Map<String, Object> activate(org.springframework.security.core.Authentication auth,
            @org.springframework.web.bind.annotation.PathVariable @jakarta.validation.constraints.Pattern(regexp = KEY) String key,
            @org.springframework.web.bind.annotation.PathVariable int version) {
        java.util.Map<String, Object> out = llm.activatePrompt(key, version);
        cache.clear();
        log.info("PROMPTS {}: activa la versión {} de {}", auth.getName(), version, key);
        return out;
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    org.springframework.http.ResponseEntity<java.util.Map<String, String>> reason(org.springframework.web.server.ResponseStatusException e) {
        return org.springframework.http.ResponseEntity.status(e.getStatusCode())
                .body(java.util.Map.of("message", e.getReason() == null ? "Error" : e.getReason()));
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
