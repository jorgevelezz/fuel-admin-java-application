package com.fuel.admin.settings;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public final class SettingsDtos {

    private SettingsDtos() {
    }

    public record ActionRow(String action, String model, String fallbackModel, String effort, int maxTokens,
                            Integer dailyPerUser, boolean enabled, boolean systemJob, String modelId, String fallbackModelId) {
    }

    public record Limits(BigDecimal globalMonthlyUsd, BigDecimal defaultMonthlyUsd, int defaultDailyCalls, Instant updatedAt) {
    }

    public record PromptRow(String action, Integer activeVersion, int versions, String note) {
    }

    public record ModelRow(String id, String model, BigDecimal inputUsdMtok, BigDecimal outputUsdMtok, BigDecimal cacheReadUsdMtok,
                           boolean supportsImages) {
    }

    public record Access(int inviteCodesActive, int inviteUses, int inviteCapacity, int accounts, int active30d,
                         int aiBlocked) {
    }

    public record SettingsResponse(Instant generatedAt, boolean canEdit, List<ActionRow> actions, Limits limits,
                                   List<PromptRow> prompts, List<ModelRow> models, Access access) {
    }

    public record LimitsChange(@NotNull @DecimalMin("0.01") BigDecimal globalMonthlyUsd,
                               @NotNull @DecimalMin("0") BigDecimal defaultMonthlyUsd,
                               @NotNull @Min(0) Integer defaultDailyCalls) {
    }

    /** dailyPerUser null = sin tope diario para esa acción. */
    public record ActionChange(@Min(0) Integer dailyPerUser, @NotNull Boolean enabled,
                               @jakarta.validation.constraints.Size(max = 60) String modelId,
                               @jakarta.validation.constraints.Size(max = 60) String fallbackModelId,
                               @jakarta.validation.constraints.Pattern(regexp = "low|medium|high|xhigh|max") String effort,
                               @Min(64) @jakarta.validation.constraints.Max(64000) Integer maxTokens) {
        /** Para los cambios que solo tocan el tope y la pausa. */
        public ActionChange(Integer dailyPerUser, Boolean enabled) {
            this(dailyPerUser, enabled, null, null, null, null);
        }
    }

    public record UserLimitsChange(@jakarta.validation.constraints.DecimalMin("0") java.math.BigDecimal monthlyUsd,
                                   @jakarta.validation.constraints.Min(0) Integer dailyCalls) {
    }

    public record BlockChange(@NotNull Boolean blocked) {
    }

    public record Done(String what, Object before, Object after) {
    }
}
