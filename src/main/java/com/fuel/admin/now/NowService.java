package com.fuel.admin.now;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.costs.ActionCapService;
import com.fuel.admin.health.ServicePinger;
import com.fuel.admin.now.NowDtos.Activity;
import com.fuel.admin.now.NowDtos.CallsSeries;
import com.fuel.admin.now.NowDtos.Kpis;
import com.fuel.admin.now.NowDtos.NowResponse;
import com.fuel.admin.now.NowDtos.RecentCall;
import com.fuel.admin.now.NowDtos.Services;

/**
 * Datos de la pestaña «Ahora». Todo es SELECT sobre fuel_llm.llm_call y las tablas de actividad de fuel_api,
 * siempre agregado: no se lee ningún texto de chats, notas ni fotos. Los «días» son los de la zona horaria
 * configurada (Europe/Madrid), no los de UTC.
 */
@Service
public class NowService {

    private final JdbcTemplate jdbc;
    private final ServicePinger pinger;
    private final Clock clock;
    private final ZoneId zone;
    private final ActionCapService actionCaps;

    public NowService(JdbcTemplate jdbc, ServicePinger pinger, Clock clock, AdminProperties props,
            ActionCapService actionCaps) {
        this.actionCaps = actionCaps;
        this.jdbc = jdbc;
        this.pinger = pinger;
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone());
    }

    public NowResponse now(Range range) {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        LocalDate today = now.toLocalDate();
        return new NowResponse(
                now.toInstant(),
                range.code(),
                kpis(range, today),
                calls(range, now),
                recentCalls(),
                activity(range, today),
                new Services(pinger.pingAll(), errorsLastHour(now.toInstant())),
                actionCaps.actionCaps());
    }

    // ---------- KPIs ----------

    /** KPIs del periodo elegido (hoy, 7 o 30 días) frente al periodo anterior de la misma longitud. */
    private Kpis kpis(Range range, LocalDate today) {
        LocalDate firstDay = today.minusDays(range.days() - 1L);
        Instant from = start(firstDay);
        Instant to = start(today.plusDays(1));
        long callsToday = countCalls(from, to);
        long callsYesterday = countCalls(start(firstDay.minusDays(range.days())), from);

        Map<String, Object> lat = jdbc.queryForMap(
                "SELECT percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95, avg(latency_ms) AS avg "
                        + "FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ? AND latency_ms IS NOT NULL",
                ts(from), ts(to));
        List<String> slow = jdbc.queryForList(
                "SELECT action_key FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ? "
                        + "AND latency_ms IS NOT NULL GROUP BY action_key ORDER BY avg(latency_ms) DESC LIMIT 1",
                String.class, ts(from), ts(to));

        BigDecimal costToday = cost(from, to); // del periodo elegido
        BigDecimal costMonth = cost(start(today.withDayOfMonth(1)), to);

        Long active = jdbc.queryForObject(
                "SELECT count(*) FROM (" // usuarios distintos con alguna actividad hoy
                        + " SELECT user_id FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ? AND user_id IS NOT NULL"
                        + " UNION SELECT user_id FROM fuel_api.meal WHERE date BETWEEN ? AND ? AND deleted_at IS NULL"
                        + " UNION SELECT user_id FROM fuel_api.workout WHERE date BETWEEN ? AND ? AND deleted_at IS NULL"
                        + " UNION SELECT user_id FROM fuel_api.weight_entry WHERE date BETWEEN ? AND ?"
                        + ") u",
                Long.class, ts(from), ts(to), firstDay, today, firstDay, today, firstDay, today);
        Long accounts = jdbc.queryForObject(
                "SELECT count(*) FROM fuel_api.app_user WHERE status <> 'deleted'", Long.class);

        return new Kpis(callsToday, callsYesterday, n(active), n(accounts),
                round(lat.get("p95")), round(lat.get("avg")), slow.isEmpty() ? null : slow.get(0),
                costToday, costMonth);
    }

    private long countCalls(Instant from, Instant to) {
        return n(jdbc.queryForObject(
                "SELECT count(*) FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ?",
                Long.class, ts(from), ts(to)));
    }

    private BigDecimal cost(Instant from, Instant to) {
        BigDecimal c = jdbc.queryForObject(
                "SELECT coalesce(sum(cost_usd), 0) FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ?",
                BigDecimal.class, ts(from), ts(to));
        return c == null ? BigDecimal.ZERO : c;
    }

    // ---------- Gráfica de llamadas ----------

    private CallsSeries calls(Range range, ZonedDateTime now) {
        LocalDate today = now.toLocalDate();
        if (range == Range.TODAY) {
            List<Long> cur = hourly(today, now.getHour());
            List<Long> prev = hourly(today.minusDays(1), 23);
            List<String> labels = new ArrayList<>();
            for (int h = 0; h < 24; h++) {
                labels.add(h + "h");
            }
            return new CallsSeries("hour", labels, cur, prev, "Hoy", "Ayer");
        }
        int days = range.days();
        LocalDate firstCurrent = today.minusDays(days - 1L);
        LocalDate firstPrevious = firstCurrent.minusDays(days);
        List<Long> cur = daily(firstCurrent, days);
        List<Long> prev = daily(firstPrevious, days);
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            LocalDate d = firstCurrent.plusDays(i);
            labels.add(d.getDayOfMonth() + "/" + d.getMonthValue());
        }
        return new CallsSeries("day", labels, cur, prev, "Últimos " + days + " días", "" + days + " días anteriores");
    }

    /** Llamadas por hora del día; las horas posteriores a lastHour quedan en null (todavía no han llegado). */
    private List<Long> hourly(LocalDate day, int lastHour) {
        long[] counts = new long[24];
        jdbc.query(
                "SELECT extract(hour FROM created_at AT TIME ZONE ?)::int AS h, count(*) AS n "
                        + "FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ? GROUP BY h",
                rs -> {
                    counts[rs.getInt("h")] = rs.getLong("n");
                }, zone.getId(), ts(start(day)), ts(start(day.plusDays(1))));
        List<Long> out = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            out.add(h <= lastHour ? counts[h] : null);
        }
        return out;
    }

    private List<Long> daily(LocalDate first, int days) {
        long[] counts = new long[days];
        jdbc.query(
                "SELECT (created_at AT TIME ZONE ?)::date AS d, count(*) AS n "
                        + "FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ? GROUP BY d",
                rs -> {
                    int i = (int) java.time.temporal.ChronoUnit.DAYS.between(first, rs.getDate("d").toLocalDate());
                    if (i >= 0 && i < days) {
                        counts[i] = rs.getLong("n");
                    }
                }, zone.getId(), ts(start(first)), ts(start(first.plusDays(days))));
        List<Long> out = new ArrayList<>();
        for (long c : counts) {
            out.add(c);
        }
        return out;
    }

    // ---------- Últimas llamadas ----------

    private List<RecentCall> recentCalls() {
        return jdbc.query(
                "SELECT c.created_at, c.action_key, c.model_name, c.latency_ms, c.cost_usd, c.status, c.user_id, u.display_name, u.email "
                        + "FROM fuel_llm.llm_call c LEFT JOIN fuel_api.app_user u ON u.id = c.user_id ORDER BY c.created_at DESC LIMIT 6",
                (rs, i) -> new RecentCall(
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getString("action_key"),
                        rs.getString("model_name"),
                        (Integer) rs.getObject("latency_ms"),
                        rs.getBigDecimal("cost_usd"),
                        rs.getString("status"),
                        rs.getString("user_id"),
                        rs.getString("display_name") != null && !rs.getString("display_name").isBlank() ? rs.getString("display_name")
                                : rs.getString("email") == null ? null : com.fuel.admin.users.UsersService.mask(rs.getString("email"))));
    }

    // ---------- Actividad de la app ----------

    private Activity activity(Range range, LocalDate today) {
        LocalDate first = today.minusDays(range.days() - 1L);
        Instant from = start(first);
        Instant to = start(today.plusDays(1));

        Map<String, Long> bySource = new LinkedHashMap<>();
        jdbc.query(
                "SELECT source, count(*) AS n FROM fuel_api.meal WHERE date >= ? AND date <= ? AND deleted_at IS NULL "
                        + "GROUP BY source ORDER BY n DESC",
                rs -> {
                    bySource.put(rs.getString("source"), rs.getLong("n"));
                }, first, today);
        long meals = bySource.values().stream().mapToLong(Long::longValue).sum();

        Long photos = jdbc.queryForObject(
                "SELECT count(*) FROM fuel_api.meal_analysis WHERE created_at >= ? AND created_at < ? AND mode = 'plato'",
                Long.class, ts(from), ts(to));
        Long workouts = jdbc.queryForObject(
                "SELECT count(*) FROM fuel_api.workout WHERE date >= ? AND date <= ? AND deleted_at IS NULL",
                Long.class, first, today);
        Long weights = jdbc.queryForObject(
                "SELECT count(*) FROM fuel_api.weight_entry WHERE date >= ? AND date <= ?", Long.class, first, today);
        return new Activity(meals, n(photos), n(workouts), n(weights), bySource);
    }

    private long errorsLastHour(Instant now) {
        return n(jdbc.queryForObject(
                "SELECT count(*) FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at <= ? "
                        + "AND status NOT IN ('ok','escalated')",
                Long.class, ts(now.minusSeconds(3600)), ts(now)));
    }

    // ---------- Utilidades ----------

    private Instant start(LocalDate day) {
        return day.atStartOfDay(zone).toInstant();
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    private static long n(Long v) {
        return v == null ? 0 : v;
    }

    private static Long round(Object v) {
        return v == null ? null : Math.round(((Number) v).doubleValue());
    }
}
