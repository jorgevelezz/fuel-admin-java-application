package com.fuel.admin.costs;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Respuesta de «Costes». Dinero y tokens agregados; los usuarios solo con un identificador corto. */
public final class CostsDtos {

    private CostsDtos() {
    }

    public record ModelCost(String model, BigDecimal costUsd, long calls, long inputTokens, long outputTokens) {
    }

    public record Kpis(
            BigDecimal spentMonthUsd,
            BigDecimal globalCapUsd,
            BigDecimal forecastMonthUsd,
            LocalDate capReachedOn,
            BigDecimal spentWeekUsd,
            BigDecimal spentPrevWeekUsd,
            BigDecimal avgAnalysisUsd,
            List<ModelCost> avgAnalysisByModel,
            long inputTokens,
            long cacheReadTokens) {
    }

    /** Coste por día y acción (las 3 con más gasto y «otras»), alineado con labels. */
    public record Daily(List<String> labels, Map<String, List<BigDecimal>> costUsd) {
    }

    public record ActionCost(String action, long calls, BigDecimal totalUsd, BigDecimal avgUsd, Long avgLatencyMs) {
    }

    /** user = id corto; userId para abrir su ficha; name = nombre o email enmascarado. */
    public record UserCost(String user, BigDecimal monthUsd, BigDecimal capUsd, long callsToday, int dailyCap,
            boolean blocked, String userId, String name) {
    }

    /** Tope diario por usuario de una acción y lo que lleva hoy el usuario que más la ha usado. */
    public record ActionCap(String action, int dailyCap, long maxCallsToday) {
    }

    public record Caps(
            BigDecimal globalSpentUsd,
            BigDecimal globalCapUsd,
            BigDecimal defaultUserMonthlyUsd,
            int defaultDailyCalls,
            long maxCallsToday) {
    }

    public record CostsResponse(
            Instant generatedAt,
            String range,
            Kpis kpis,
            Daily daily,
            List<ModelCost> byModel,
            Caps caps,
            List<ActionCap> actionCaps,
            List<ActionCost> byAction,
            List<UserCost> byUser) {
    }
}
