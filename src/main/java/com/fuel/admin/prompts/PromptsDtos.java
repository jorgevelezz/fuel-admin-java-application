package com.fuel.admin.prompts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PromptsDtos {

    private PromptsDtos() {
    }

    public record Kpis(int enabledActions, int totalVersions, int escalatingActions, long sonnetCalls, int sonnetCallsPct,
                       int sonnetCostPct, long inputTokens, long cacheReadTokens) {
    }

    /** Una fila de «rendimiento por versión»: lo que cuesta y tarda cada versión de prompt con cada modelo. */
    public record VersionPerf(String action, Integer version, boolean active, String model, long calls, BigDecimal costUsd,
                              Long avgLatencyMs, long errors) {
    }

    public record SpendSlice(String label, BigDecimal costUsd) {
    }

    /** Modelo base, escalado, reserva y límites de una acción (sin el texto del prompt). */
    public record ActionConfig(String action, String model, String escalateModel, String escalateWhen, String fallbackModel,
                               int maxTokens, String effort, Integer dailyPerUser, boolean systemJob) {
    }

    public record Escalation(long resolvedCheap, long escalated, BigDecimal escalatedModelCostUsd) {
    }

    public record PromptVersions(String action, Integer activeVersion, int versions, Instant activeCreatedAt) {
    }

    public record PromptsResponse(Instant generatedAt, String range, Kpis kpis, List<VersionPerf> byVersion,
                                  List<SpendSlice> spendByVersion, List<ActionConfig> actions, Escalation escalation,
                                  List<PromptVersions> versions) {
    }
}
