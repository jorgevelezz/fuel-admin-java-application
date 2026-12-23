package com.fuel.admin.catalogs;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.invites.FuelApiClient;

/**
 * Importar catálogos desde el panel: importador de ejercicios (wger) y traducción de ejercicios con IA.
 * El panel solo hace de puente hacia fuel-api (con la clave de servicio, que el navegador nunca ve) y protege
 * todo con el JWT del panel; no escribe nunca en la base.
 */
@Validated
@RestController
@RequestMapping("/api/v1/catalogs")
public class CatalogsController {

    private static final Logger log = LoggerFactory.getLogger(CatalogsController.class);
    private static final String IMPORTS = "/exercise-imports";
    private static final String TRANSLATIONS = "/exercise-translations";

    private final FuelApiClient api;

    public CatalogsController(FuelApiClient api) {
        this.api = api;
    }

    public record ImportRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String source,
                                @Min(0) @Max(5000) Integer limit, Boolean withMedia) {
        Map<String, Object> body() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("source", source);
            m.put("limit", limit == null ? 0 : limit);
            m.put("withMedia", withMedia == null || withMedia);
            return m;
        }
    }

    public record LangRequest(@Pattern(regexp = "[a-zA-Z]{2,3}") String lang, @Min(1) @Max(4) Integer concurrency) {
        Map<String, Object> body() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("lang", lang == null ? "es" : lang.toLowerCase());
            if (concurrency != null) m.put("concurrency", concurrency);
            return m;
        }
    }

    public record TextRequest(@NotBlank @Size(max = 4000) String text) {
    }

    public record ReviewRequest(Boolean reviewed) {
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    ResponseEntity<Map<String, String>> reason(org.springframework.web.server.ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", e.getReason() == null ? "Error" : e.getReason()));
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(jakarta.validation.ConstraintViolationException.class)
    ResponseEntity<Map<String, String>> invalid(jakarta.validation.ConstraintViolationException e) {
        return ResponseEntity.badRequest().body(Map.of("message", "Revisa los datos: alguno no tiene un valor válido"));
    }

    // ---- Importar (ejercicios) ----

    @GetMapping("/exercises/imports/sources")
    public ResponseEntity<String> sources() {
        return api.forward(HttpMethod.GET, IMPORTS + "/sources", null, null);
    }

    @GetMapping("/exercises/imports")
    public ResponseEntity<String> imports() {
        return api.forward(HttpMethod.GET, IMPORTS, null, null);
    }

    @GetMapping("/exercises/imports/{id}")
    public ResponseEntity<String> importJob(@PathVariable UUID id) {
        return api.forward(HttpMethod.GET, IMPORTS + "/" + id, null, null);
    }

    @PostMapping("/exercises/imports/simulate")
    public ResponseEntity<String> simulateImport(@Valid @RequestBody ImportRequest in) {
        return api.forward(HttpMethod.POST, IMPORTS + "/simulate", null, in.body());
    }

    @PostMapping("/exercises/imports")
    public ResponseEntity<String> startImport(Authentication auth, @Valid @RequestBody ImportRequest in) {
        log.info("Panel: {} lanza la importación de {} (límite {})", auth.getName(), in.source(), in.limit());
        return api.forward(HttpMethod.POST, IMPORTS, null, in.body());
    }

    @PostMapping("/exercises/imports/{id}/undo")
    public ResponseEntity<String> undoImport(Authentication auth, @PathVariable UUID id) {
        log.info("Panel: {} deshace la importación {}", auth.getName(), id);
        return api.forward(HttpMethod.POST, IMPORTS + "/" + id + "/undo", null, Map.of());
    }

    // ---- Traducciones (ejercicios) ----

    @PostMapping("/exercises/translations/simulate")
    public ResponseEntity<String> simulateTranslation(@Valid @RequestBody(required = false) LangRequest in) {
        return api.forward(HttpMethod.POST, TRANSLATIONS + "/simulate", null, (in == null ? new LangRequest(null, null) : in).body());
    }

    @PostMapping("/exercises/translations")
    public ResponseEntity<String> startTranslation(Authentication auth, @Valid @RequestBody(required = false) LangRequest in) {
        LangRequest r = in == null ? new LangRequest(null, null) : in;
        log.info("Panel: {} lanza la traducción de ejercicios a {}", auth.getName(), r.body().get("lang"));
        return api.forward(HttpMethod.POST, TRANSLATIONS, null, r.body());
    }

    @GetMapping("/exercises/translations")
    public ResponseEntity<String> translationStatus() {
        return api.forward(HttpMethod.GET, TRANSLATIONS, null, null);
    }

    @PostMapping("/exercises/translations/undo")
    public ResponseEntity<String> undoTranslation(Authentication auth, @Valid @RequestBody(required = false) LangRequest in) {
        LangRequest r = in == null ? new LangRequest(null, null) : in;
        log.info("Panel: {} deshace las traducciones de IA sin revisar ({})", auth.getName(), r.body().get("lang"));
        return api.forward(HttpMethod.POST, TRANSLATIONS + "/undo", null, Map.of("lang", r.body().get("lang")));
    }

    @GetMapping("/exercises/translations/items")
    public ResponseEntity<String> items(@RequestParam(required = false) @Pattern(regexp = "[a-zA-Z]{2,3}") String lang,
                                        @RequestParam(required = false) @Pattern(regexp = "name|description") String field,
                                        @RequestParam(required = false) @Pattern(regexp = "import|ai|human") String source,
                                        @RequestParam(required = false) Boolean reviewed,
                                        @RequestParam(required = false) @Size(max = 100) String q,
                                        @RequestParam(defaultValue = "0") @Min(0) int page,
                                        @RequestParam(defaultValue = "30") @Min(1) @Max(100) int size) {
        Map<String, String> query = new HashMap<>();
        query.put("lang", lang == null ? "es" : lang.toLowerCase());
        if (field != null) query.put("field", field);
        if (source != null) query.put("source", source);
        if (reviewed != null) query.put("reviewed", reviewed.toString());
        if (q != null && !q.isBlank()) query.put("q", q.trim());
        query.put("page", String.valueOf(page));
        query.put("size", String.valueOf(size));
        return api.forward(HttpMethod.GET, TRANSLATIONS + "/items", query, null);
    }

    @PutMapping("/exercises/translations/items/{id}")
    public ResponseEntity<String> edit(Authentication auth, @PathVariable UUID id, @Valid @RequestBody TextRequest in) {
        log.info("Panel: {} corrige la traducción {}", auth.getName(), id);
        return api.forward(HttpMethod.PUT, TRANSLATIONS + "/items/" + id, null, Map.of("text", in.text()));
    }

    @PostMapping("/exercises/translations/items/{id}/review")
    public ResponseEntity<String> review(@PathVariable UUID id, @RequestBody(required = false) ReviewRequest in) {
        boolean reviewed = in == null || in.reviewed() == null || in.reviewed();
        return api.forward(HttpMethod.POST, TRANSLATIONS + "/items/" + id + "/review", null, Map.of("reviewed", reviewed));
    }
}
