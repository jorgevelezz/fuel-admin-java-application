package com.fuel.admin.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Ajustes del panel (prefijo fuel.admin). */
@ConfigurationProperties(prefix = "fuel.admin")
public record AdminProperties(
        String jwtSecret,
        int tokenHours,
        List<String> adminEmails,
        List<String> corsAllowedOrigins,
        String timezone,
        String apiHealthUrl,
        String llmHealthUrl,
        String llmUrl,
        String llmAdminKey,
        String apiUrl,
        String apiAdminKey,
        String webUrl) {

    public AdminProperties {
        adminEmails = adminEmails == null ? List.of() : adminEmails;
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : corsAllowedOrigins;
        if (tokenHours <= 0) {
            tokenHours = 8;
        }
        if (timezone == null || timezone.isBlank()) {
            timezone = "Europe/Madrid";
        }
    }
}
