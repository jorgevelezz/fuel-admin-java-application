package com.fuel.admin.insights;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fuel.admin.health.ServiceStatus;

public final class InsightsDtos {

    private InsightsDtos() {
    }

    // ---- Retención ----
    /** Una persona de una semana de alta: en qué semanas siguientes volvió y cuándo fue la última vez. */
    public record CohortMember(String userId, String name, List<Boolean> weeks, java.time.LocalDate lastActive) {
    }

    public record Cohort(String week, int signups, List<Integer> retained, List<CohortMember> members) {
    }

    public record RetentionResponse(Instant generatedAt, int accounts, int activeToday, int active7d, int active30d,
                                    List<Cohort> cohorts) {
    }

    // ---- Calidad de la IA ----
    public record ActionQuality(String action, long calls, long ok, long escalated, long refused, long invalid, long errors,
                                Long avgLatencyMs, Long p95LatencyMs) {
    }

    /** saved = análisis que acabaron guardados como comida; rounds = cuántos necesitaron 1, 2, 3 o 4+ rondas. */
    public record Analyses(long total, double avgRounds, long overTwoRounds, Map<String, Long> modes, long saved,
                           Map<String, Long> rounds) {
    }

    /** Un día del periodo: llamadas intentadas y cuántas fueron mal. */
    public record QualityDay(String day, long calls, long problems) {
    }

    /** Una llamada que fue mal, con quién y cuándo, para poder ir a verla. */
    public record Problem(Instant at, String action, String status, String model, String userId, String user, Integer promptVersion) {
    }

    public record QualityResponse(Instant generatedAt, String range, long calls, long successful, long problems,
                                  List<ActionQuality> byAction, Analyses analyses, List<QualityDay> daily, List<Problem> recentProblems) {
    }

    // ---- Alertas ----
    public record Alert(String level, String title, String detail) {
    }

    public record EmailStatus(boolean configured, String note) {
    }

    public record AlertsResponse(Instant generatedAt, List<Alert> alerts, EmailStatus email) {
    }

    // ---- Infraestructura ----
    public record TableSize(String table, long bytes, long rows) {
    }

    public record InfraResponse(Instant generatedAt, long dbBytes, long dbLimitBytes, Map<String, Long> schemaBytes,
                                List<TableSize> tables, Integer connections, double aiSpentMonthUsd,
                                List<ServiceStatus> services, boolean billingConnected) {
    }
}
