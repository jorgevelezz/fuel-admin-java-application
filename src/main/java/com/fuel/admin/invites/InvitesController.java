package com.fuel.admin.invites;

import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.config.AdminProperties;

/** Invitaciones de Fuel (listar, crear con rol y revocar) a través de fuel-api; con enlace de alta ya armado. */
@RestController
@RequestMapping("/api/v1/invites")
public class InvitesController {

    private static final Logger log = LoggerFactory.getLogger(InvitesController.class);

    private final FuelApiClient api;
    private final String webUrl;

    public InvitesController(FuelApiClient api, AdminProperties props) {
        this.api = api;
        this.webUrl = props.webUrl() == null ? "" : props.webUrl().replaceAll("/+$", "");
    }

    public record CreateInvites(@Min(1) @Max(20) int count, @Min(1) @Max(100) int maxUses,
                                @Min(1) @Max(90) int expiresInDays,
                                @Pattern(regexp = "user|tester") String role) {
    }

    public record InvitesResponse(boolean connected, String signupBase, List<Map<String, Object>> invites) {
    }

    @GetMapping
    public InvitesResponse list() {
        if (!api.configured()) {
            return new InvitesResponse(false, signupBase(), List.of());
        }
        return new InvitesResponse(true, signupBase(), api.list());
    }

    @PostMapping
    public InvitesResponse create(Authentication auth, @Valid @RequestBody CreateInvites in) {
        List<Map<String, Object>> made = api.create(Map.of("count", in.count(), "maxUses", in.maxUses(),
                "expiresInDays", in.expiresInDays(), "role", in.role()));
        log.info("Panel: {} crea {} códigos de invitación (rol {}, {} usos, {} días)", auth.getName(), made.size(),
                in.role(), in.maxUses(), in.expiresInDays());
        return new InvitesResponse(true, signupBase(), made);
    }

    @DeleteMapping("/{code}")
    public Map<String, Object> revoke(Authentication auth, @PathVariable @Pattern(regexp = "[A-Za-z0-9-]{3,40}") String code) {
        Map<String, Object> done = api.revoke(code);
        log.info("Panel: {} revoca un código de invitación", auth.getName());
        return done;
    }

    private String signupBase() {
        return webUrl.isEmpty() ? "" : webUrl + "/#/registro?codigo=";
    }
}
