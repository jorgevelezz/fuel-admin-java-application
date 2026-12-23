package com.fuel.admin.users;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class UsersDtos {

    private UsersDtos() {
    }

    public record Kpis(int accounts, int active, int deleted, int admins, int active7d, int active30d, int signups30d,
                       int invitesFree, int invitesTotal, int regulars, int trainers7d, int workouts7d) {
    }

    public record Series(List<String> labels, List<Integer> active, List<Integer> signups) {
    }

    public record Goals(int deficit, int volume, int maintenance) {
    }

    /** Embudo: alta → alguna comida → habló con el coach → comidas en 5 días distintos. */
    public record Funnel(int signedUp, int loggedMeal, int usedCoach, int fiveDays) {
    }

    /** Cuentas (de las activas) que han usado cada función alguna vez. */
    public record Features(int accounts, int meals, int chat, int analysis, int workouts, int savedDishes, int fastingOrPlan) {
    }

    public record Ai(BigDecimal spentMonthUsd, BigDecimal globalCapUsd, int usersWithAi, int usersBlocked,
                     BigDecimal avgPerUserUsd) {
    }

    public record Health(int withWeight7d, int withoutGoal, int inactive7d, int unreadFeedback) {
    }

    public record UserRow(String userId, String name, String email, String role, String goal, Instant lastLogin, long meals7d,
                          long aiCallsMonth, BigDecimal costMonthUsd, String status, long workouts7d) {
    }

    public record UsersResponse(Instant generatedAt, String range, Kpis kpis, Series series, Goals goals, Funnel funnel,
                                Features features, Map<String, Long> mealsBySource, Ai ai, Health health,
                                List<UserRow> users) {
    }
}
