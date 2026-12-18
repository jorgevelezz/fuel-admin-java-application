package com.fuel.admin.errors;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Respuesta de «Errores». Solo códigos, recuentos y tiempos: nunca el texto de chats, notas ni errores. */
public final class ErrorsDtos {

    private ErrorsDtos() {
    }

    public record LastError(Instant at, String code) {
    }

    public record Kpis(
            long errors,
            long requests,
            LastError lastError,
            long providerRejected,
            Instant lastProviderRejected,
            long newFeedback,
            Map<String, Long> newFeedbackByKind,
            long unresolvedBarcodes) {
    }

    /** Errores por día y código: counts[código] alineado con labels. */
    public record ByDay(List<String> labels, Map<String, List<Long>> counts) {
    }

    public record CodeCount(String code, long count) {
    }

    public record RecentError(Instant at, String action, String code, String requestId, String userId, String user) {
    }

    /** Un análisis de comida que necesitó 3 rondas o más: quién, cuándo, de qué tipo y si acabó guardado como comida. */
    public record RoundsItem(String id, Instant at, String userId, String user, String mode, int rounds, boolean saved) {
    }

    /** Un código de barras que la app no supo resolver, con el motivo y lo que dijo Open Food Facts. */
    public record BarcodeItem(String barcode, String reason, int times, String offName, String offBrand, Instant firstSeen,
                              Instant lastSeen) {
    }

    public record ActionLatency(String action, long avgMs) {
    }

    public record Inbox(long newFeedback, Map<String, Long> newFeedbackByKind, long unresolvedBarcodes,
            long manyRoundsAnalyses) {
    }

    public record ErrorsResponse(
            Instant generatedAt,
            String range,
            Kpis kpis,
            ByDay byDay,
            List<CodeCount> byCode,
            List<RecentError> recent,
            List<ActionLatency> latencyByAction,
            Inbox inbox,
            long maintenance) {
    }
}
