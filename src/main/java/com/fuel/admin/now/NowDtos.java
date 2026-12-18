package com.fuel.admin.now;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fuel.admin.costs.CostsDtos.ActionCap;
import com.fuel.admin.health.ServiceStatus;

/** Respuesta de «Ahora». Solo recuentos y métricas: nunca chats, fotos ni notas. */
public final class NowDtos {

    private NowDtos() {
    }

    public record Kpis(
            long aiCallsToday,
            long aiCallsYesterday,
            long activeUsersToday,
            long totalAccounts,
            Long latencyP95Ms,
            Long latencyAvgMs,
            String slowestAction,
            BigDecimal costTodayUsd,
            BigDecimal costMonthUsd) {
    }

    /** Dos series alineadas (periodo actual y el anterior); null = todavía no ha llegado esa hora. */
    public record CallsSeries(
            String granularity,
            List<String> labels,
            List<Long> current,
            List<Long> previous,
            String currentLabel,
            String previousLabel) {
    }

    /** userId/user: de quién era, para abrir su ficha (null en tareas del sistema). */
    public record RecentCall(Instant at, String action, String model, Integer latencyMs, BigDecimal costUsd,
            String status, String userId, String user) {
    }

    public record Activity(
            long meals,
            long photoAnalyses,
            long workouts,
            long weighIns,
            Map<String, Long> mealsBySource) {
    }

    public record Services(List<ServiceStatus> items, long errorsLastHour) {
    }

    public record NowResponse(
            Instant generatedAt,
            String range,
            Kpis kpis,
            CallsSeries calls,
            List<RecentCall> recentCalls,
            Activity activity,
            Services services,
            List<ActionCap> actionCaps) {
    }
}
