package com.fuel.admin.users;

import java.math.BigDecimal;
import java.time.Instant;

public final class UserDetailDtos {

    private UserDetailDtos() {
    }

    /** Recuentos de actividad: nunca el contenido de chats, fotos ni notas. */
    public record Activity(long meals, long workouts, long weights, long analyses, long chatMessages) {
    }

    public record Ai(long callsMonth, BigDecimal costMonthUsd, long callsToday, BigDecimal monthlyCapUsd, int dailyCap,
                     boolean ownCaps, boolean blocked, String blockedReason) {
    }

    public record UserDetail(String userId, String name, String email, String role, String accountStatus, String goal, Instant createdAt,
                             Instant lastLogin, long openSessions, Activity activity, Ai ai) {
    }
}
