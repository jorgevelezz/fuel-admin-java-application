package com.fuel.admin.insights;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fuel.admin.health.ServiceStatus;

public final class InsightsDtos {

    private InsightsDtos() {
    }

    // ---- Retención ----
    public record Cohort(String week, int signups, List<Integer> retained) {
    }

    public record RetentionResponse(Instant generatedAt, int accounts, int activeToday, int active7d, int active30d,
                                    List<Cohort> cohorts) {
    }

    // ---- Calidad de la IA ----
    public record ActionQuality(String action, long calls, long ok, long escalated, long refused, long invalid, long errors) {
    }

    public record Analyses(long total, double avgRounds, long overTwoRounds, Map<String, Long> modes) {
    }

    public record QualityResponse(Instant generatedAt, String range, long calls, long successful, long problems,
                                  List<ActionQuality> byAction, Analyses analyses) {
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
