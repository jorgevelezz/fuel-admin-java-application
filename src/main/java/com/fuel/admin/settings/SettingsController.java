package com.fuel.admin.settings;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.settings.SettingsDtos.ActionChange;
import com.fuel.admin.settings.SettingsDtos.BlockChange;
import com.fuel.admin.settings.SettingsDtos.Done;
import com.fuel.admin.settings.SettingsDtos.LimitsChange;
import com.fuel.admin.settings.SettingsDtos.SettingsResponse;
import com.fuel.admin.settings.SettingsDtos.UserLimitsChange;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

@RestController
@RequestMapping("/api/v1/settings")
public class SettingsController {

    private final SettingsService settings;

    public SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    public SettingsResponse settings() {
        return settings.settings();
    }

    @PutMapping("/limits")
    public Done limits(Authentication auth, @Valid @RequestBody LimitsChange in) {
        return settings.changeLimits(auth.getName(), in);
    }

    @PutMapping("/actions/{key}")
    public Done action(Authentication auth, @PathVariable @Pattern(regexp = "[a-z0-9-]{1,60}") String key,
            @Valid @RequestBody ActionChange in) {
        return settings.changeAction(auth.getName(), key, in);
    }

    /** Tope propio de una persona; null en un campo = vuelve al tope por defecto. */
    @PutMapping("/users/{userId}/limits")
    public Done userLimits(Authentication auth, @PathVariable UUID userId, @Valid @RequestBody UserLimitsChange in) {
        return settings.changeUserLimits(auth.getName(), userId.toString(), in);
    }

    @PutMapping("/users/{userId}/block")
    public Done block(Authentication auth, @PathVariable UUID userId, @Valid @RequestBody BlockChange in) {
        return settings.changeBlock(auth.getName(), userId.toString(), in.blocked());
    }
}
