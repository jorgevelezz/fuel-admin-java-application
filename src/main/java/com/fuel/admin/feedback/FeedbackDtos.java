package com.fuel.admin.feedback;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class FeedbackDtos {

    private FeedbackDtos() {
    }

    /** Un comentario que la persona envió a propósito al equipo. El correo va enmascarado. */
    public record Item(String id, String kind, String message, String screen, String appVersion, String device,
                       String status, Instant createdAt, String user) {
    }

    public record FeedbackPage(List<Item> items, int page, int size, long total, Map<String, Long> byStatus) {
    }
}
