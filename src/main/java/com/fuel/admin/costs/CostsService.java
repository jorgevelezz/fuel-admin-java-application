package com.fuel.admin.costs;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.costs.CostsDtos.ActionCost;
import com.fuel.admin.costs.CostsDtos.Caps;
import com.fuel.admin.costs.CostsDtos.CostsResponse;
import com.fuel.admin.costs.CostsDtos.Daily;
import com.fuel.admin.costs.CostsDtos.Kpis;
import com.fuel.admin.costs.CostsDtos.ModelCost;
import com.fuel.admin.costs.CostsDtos.UserCost;
import com.fuel.admin.now.Range;

/**
 * Datos de la pestaña «Costes», sobre fuel_llm.llm_call (coste en dólares y tokens de cada llamada) y
 * fuel_llm.llm_user_limit. Los topes por defecto y el global son de la configuración de fuel-llm-manager y
 * llegan como propiedades del panel (solo se muestran). Los usuarios salen solo con un identificador corto.
 */
@Service
public class CostsService {

    private static final String OTHER = "otras";
    private static final int TOP_ACTIONS = 3;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;
    private final AdminProperties props;
    private final ActionCapService actionCaps;

    public CostsService(JdbcTemplate jdbc, Clock clock, AdminProperties props, ActionCapService actionCaps) {
        this.actionCaps = actionCaps;
        this.jdbc = jdbc;
        this.clock = clock;
        this.props = props;
        this.zone = ZoneId.of(props.timezone());
    }

    public CostsResponse costs(Range range) {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        LocalDate today = now.toLocalDate();
        Timestamp tomorrow = ts(start(today.plusDays(1)));
        Timestamp monthStart = ts(start(today.withDayOfMonth(1)));
        Timestamp todayStart = ts(start(today));

        BigDecimal spent = sum(monthStart, tomorrow);
        BigDecimal last7 = sum(ts(start(today.minusDays(6))), tomorrow);
        int remaining = today.lengthOfMonth() - today.getDayOfMonth();
        BigDecimal forecast = spent.add(last7.divide(BigDecimal.valueOf(7), 8, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(remaining))).setScale(6, RoundingMode.HALF_UP);

        LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        BigDecimal spentWeek = sum(ts(start(weekStart)), tomorrow);
        BigDecimal spentPrevWeek = sum(ts(start(weekStart.minusWeeks(1))), ts(start(weekStart)));
        DefaultLimits caps = defaultLimits();
        LocalDate capDate = capReachedOn(today, spent, last7, caps.globalMonthlyUsd());

        long[] tokens = jdbc.queryForObject(
                "SELECT coalesce(sum(input_tokens),0), coalesce(sum(cache_read_tokens),0) FROM fuel_llm.llm_call "
                        + "WHERE created_at >= ? AND created_at < ?",
                (rs, i) -> new long[] { rs.getLong(1), rs.getLong(2) }, monthStart, tomorrow);

        List<ModelCost> byModel = byModel(monthStart, tomorrow, null);
        List<ModelCost> analysisByModel = byModel(monthStart, tomorrow, "meal-analysis");
        long analysisCalls = analysisByModel.stream().mapToLong(ModelCost::calls).sum();
        BigDecimal analysisCost = analysisByModel.stream().map(ModelCost::costUsd).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal avgAnalysis = analysisCalls == 0 ? null
                : analysisCost.divide(BigDecimal.valueOf(analysisCalls), 6, RoundingMode.HALF_UP);

        List<UserCost> users = users(monthStart, tomorrow, todayStart, caps);
        long maxCalls = users.stream().mapToLong(UserCost::callsToday).max().orElse(0);

        return new CostsResponse(
                now.toInstant(),
                range.code(),
                new Kpis(spent, caps.globalMonthlyUsd(), forecast, capDate,
                        spentWeek, spentPrevWeek, avgAnalysis, analysisByModel, tokens[0], tokens[1]),
                daily(today, range.days()),
                byModel,
                new Caps(spent, caps.globalMonthlyUsd(), caps.defaultMonthlyUsd(), caps.defaultDailyCalls(),
                        maxCalls),
                actionCaps.actionCaps(),
                byAction(monthStart, tomorrow),
                users);
    }

    private record DefaultLimits(BigDecimal globalMonthlyUsd, BigDecimal defaultMonthlyUsd, int defaultDailyCalls) {
    }

    /** Topes por defecto del llm-manager (fila única de fuel_llm.llm_limits, editable desde allí). */
    private DefaultLimits defaultLimits() {
        // Si la fila no existe (migración a medias) no se cae: se usan los valores de fábrica de la V10 (25 $ / 3 $ / 60).
        List<DefaultLimits> rows = jdbc.query(
                "SELECT global_monthly_usd, default_monthly_usd, default_daily_calls FROM fuel_llm.llm_limits WHERE id = 1",
                (rs, i) -> new DefaultLimits(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getInt(3)));
        return rows.isEmpty() ? new DefaultLimits(new BigDecimal("25.00"), new BigDecimal("3.00"), 60) : rows.get(0);
    }

    /**
     * Día del mes en que se llegaría al tope global al ritmo de los últimos 7 días: hoy si ya se pasó; nada si no hay
     * ritmo o si el tope no se alcanza este mes.
     */
    static LocalDate capReachedOn(LocalDate today, BigDecimal spent, BigDecimal last7, BigDecimal cap) {
        BigDecimal remaining = cap.subtract(spent);
        if (remaining.signum() <= 0) {
            return today;
        }
        BigDecimal pace = last7.divide(BigDecimal.valueOf(7), 8, RoundingMode.HALF_UP);
        if (pace.signum() <= 0) {
            return null;
        }
        long days = remaining.divide(pace, 0, RoundingMode.CEILING).longValue();
        LocalDate date = today.plusDays(days);
        return date.getMonth() == today.getMonth() ? date : null;
    }

    private BigDecimal sum(Timestamp from, Timestamp to) {
        BigDecimal v = jdbc.queryForObject(
                "SELECT coalesce(sum(cost_usd), 0) FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ?",
                BigDecimal.class, from, to);
        return v == null ? BigDecimal.ZERO : v;
    }

    private List<ModelCost> byModel(Timestamp from, Timestamp to, String action) {
        String filter = action == null ? "" : " AND action_key = '" + action.replace("'", "") + "'";
        return jdbc.query(
                "SELECT coalesce(model_name, 'sin modelo') AS model, sum(cost_usd) AS cost, count(*) AS calls, "
                        + "sum(input_tokens) AS tin, sum(output_tokens) AS tout FROM fuel_llm.llm_call "
                        + "WHERE created_at >= ? AND created_at < ? AND status IN ('ok','escalated')" + filter
                        + " GROUP BY 1 ORDER BY cost DESC",
                (rs, i) -> new ModelCost(rs.getString("model"), rs.getBigDecimal("cost"), rs.getLong("calls"),
                        rs.getLong("tin"), rs.getLong("tout")),
                from, to);
    }

    private Daily daily(LocalDate today, int days) {
        LocalDate first = today.minusDays(days - 1L);
        Timestamp from = ts(start(first));
        Timestamp to = ts(start(today.plusDays(1)));
        List<String> top = jdbc.queryForList(
                "SELECT action_key FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ? "
                        + "GROUP BY action_key ORDER BY sum(cost_usd) DESC, action_key LIMIT " + TOP_ACTIONS,
                String.class, from, to);
        Map<String, List<BigDecimal>> series = new LinkedHashMap<>();
        top.forEach(a -> series.put(a, zeros(days)));
        series.put(OTHER, zeros(days));
        jdbc.query("SELECT action_key, (created_at AT TIME ZONE ?)::date AS d, sum(cost_usd) AS c FROM fuel_llm.llm_call "
                + "WHERE created_at >= ? AND created_at < ? GROUP BY 1, 2",
                rs -> {
                    int i = (int) ChronoUnit.DAYS.between(first, rs.getDate("d").toLocalDate());
                    String key = series.containsKey(rs.getString("action_key")) ? rs.getString("action_key") : OTHER;
                    if (i >= 0 && i < days) {
                        series.get(key).set(i, series.get(key).get(i).add(rs.getBigDecimal("c")));
                    }
                }, zone.getId(), from, to);
        if (series.get(OTHER).stream().allMatch(v -> v.signum() == 0)) {
            series.remove(OTHER);
        }
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            LocalDate d = first.plusDays(i);
            labels.add(d.getDayOfMonth() + "/" + d.getMonthValue());
        }
        return new Daily(labels, series);
    }

    private static List<BigDecimal> zeros(int n) {
        return new ArrayList<>(Collections.nCopies(n, BigDecimal.ZERO));
    }

    private List<ActionCost> byAction(Timestamp from, Timestamp to) {
        return jdbc.query(
                "SELECT action_key, count(*) AS calls, sum(cost_usd) AS total, avg(cost_usd) AS avg, "
                        + "avg(latency_ms) FILTER (WHERE status IN ('ok','escalated')) AS lat FROM fuel_llm.llm_call "
                        + "WHERE created_at >= ? AND created_at < ? GROUP BY action_key ORDER BY total DESC, action_key",
                (rs, i) -> new ActionCost(rs.getString("action_key"), rs.getLong("calls"), rs.getBigDecimal("total"),
                        rs.getBigDecimal("avg"), rs.getObject("lat") == null ? null : Math.round(rs.getDouble("lat"))),
                from, to);
    }

    private List<UserCost> users(Timestamp monthStart, Timestamp to, Timestamp todayStart, DefaultLimits limits) {
        return jdbc.query(
                "SELECT c.user_id, c.month_usd, coalesce(c.today_calls, 0) AS today, l.monthly_usd, l.daily_calls, "
                        + "coalesce(l.blocked, false) AS blocked, u.display_name, u.email FROM ("
                        + " SELECT user_id, sum(cost_usd) AS month_usd, count(*) FILTER (WHERE created_at >= ?) AS today_calls "
                        + " FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ? AND user_id IS NOT NULL "
                        + " GROUP BY user_id) c LEFT JOIN fuel_llm.llm_user_limit l ON l.user_id = c.user_id "
                        + "LEFT JOIN fuel_api.app_user u ON u.id = c.user_id "
                        + "ORDER BY c.month_usd DESC, c.user_id LIMIT 8",
                (rs, i) -> new UserCost(
                        rs.getString("user_id").substring(0, 8),
                        rs.getBigDecimal("month_usd"),
                        rs.getBigDecimal("monthly_usd") == null ? limits.defaultMonthlyUsd() : rs.getBigDecimal("monthly_usd"),
                        rs.getLong("today"),
                        rs.getObject("daily_calls") == null ? limits.defaultDailyCalls() : rs.getInt("daily_calls"),
                        rs.getBoolean("blocked"),
                        rs.getString("user_id"),
                        rs.getString("display_name") != null && !rs.getString("display_name").isBlank() ? rs.getString("display_name")
                                : rs.getString("email") == null ? null : com.fuel.admin.users.UsersService.mask(rs.getString("email"))),
                todayStart, monthStart, to);
    }

    private Instant start(LocalDate day) {
        return day.atStartOfDay(zone).toInstant();
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }
}
