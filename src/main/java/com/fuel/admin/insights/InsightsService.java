package com.fuel.admin.insights;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.costs.ActionCapService;
import com.fuel.admin.costs.CostsDtos.ActionCap;
import com.fuel.admin.health.ServicePinger;
import com.fuel.admin.health.ServiceStatus;
import com.fuel.admin.insights.InsightsDtos.ActionQuality;
import com.fuel.admin.insights.InsightsDtos.Alert;
import com.fuel.admin.insights.InsightsDtos.AlertsResponse;
import com.fuel.admin.insights.InsightsDtos.Analyses;
import com.fuel.admin.insights.InsightsDtos.Cohort;
import com.fuel.admin.insights.InsightsDtos.EmailStatus;
import com.fuel.admin.insights.InsightsDtos.InfraResponse;
import com.fuel.admin.insights.InsightsDtos.QualityResponse;
import com.fuel.admin.insights.InsightsDtos.Problem;
import com.fuel.admin.insights.InsightsDtos.QualityDay;
import com.fuel.admin.insights.InsightsDtos.RetentionResponse;
import com.fuel.admin.insights.InsightsDtos.TableSize;
import com.fuel.admin.now.Range;

/** Pestañas Retención, Calidad de la IA, Alertas e Infraestructura. Solo lectura y solo recuentos. */
@Service
public class InsightsService {

    private static final String LIVE = "u.status = 'active' AND u.deleted_at IS NULL";

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;
    private final ActionCapService actionCaps;
    private final ServicePinger pinger;
    private final long dbLimitBytes;

    public InsightsService(JdbcTemplate jdbc, Clock clock, AdminProperties props, ActionCapService actionCaps, ServicePinger pinger,
            @Value("${fuel.admin.db-limit-mb:1024}") long dbLimitMb) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone());
        this.actionCaps = actionCaps;
        this.pinger = pinger;
        this.dbLimitBytes = dbLimitMb * 1024 * 1024;
    }

    private long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    // ---------------- Retención ----------------

    private static final String ACTIVITY = "SELECT user_id, date AS d FROM fuel_api.meal WHERE deleted_at IS NULL "
            + "UNION SELECT user_id, date FROM fuel_api.workout WHERE deleted_at IS NULL "
            + "UNION SELECT user_id, date FROM fuel_api.weight_entry";

    public RetentionResponse retention() {
        LocalDate today = ZonedDateTime.now(clock).withZoneSameInstant(zone).toLocalDate();
        int accounts = (int) count("SELECT count(*) FROM fuel_api.app_user u WHERE " + LIVE);
        int a0 = (int) count("SELECT count(DISTINCT user_id) FROM (" + ACTIVITY + ") a WHERE d = ?", today);
        int a7 = (int) count("SELECT count(DISTINCT user_id) FROM (" + ACTIVITY + ") a WHERE d > ?", today.minusDays(7));
        int a30 = (int) count("SELECT count(DISTINCT user_id) FROM (" + ACTIVITY + ") a WHERE d > ?", today.minusDays(30));

        LocalDate thisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate first = thisWeek.minusWeeks(7);
        // semana de alta de cada persona
        Map<String, LocalDate> signup = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        jdbc.query("SELECT u.id, u.created_at, u.display_name, u.email FROM fuel_api.app_user u WHERE " + LIVE, rs -> {
            LocalDate d = rs.getTimestamp(2).toInstant().atZone(zone).toLocalDate();
            signup.put(rs.getString(1), d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
            String n = rs.getString(3);
            names.put(rs.getString(1), n != null && !n.isBlank() ? n : com.fuel.admin.users.UsersService.mask(rs.getString(4)));
        });
        Map<String, LocalDate> last = new HashMap<>();
        // semanas con actividad de cada persona
        Map<String, Set<LocalDate>> weeks = new HashMap<>();
        jdbc.query("SELECT user_id, d FROM (" + ACTIVITY + ") a", rs -> {
            LocalDate d = rs.getDate(2).toLocalDate();
            last.merge(rs.getString(1), d, (a, b) -> a.isAfter(b) ? a : b);
            weeks.computeIfAbsent(rs.getString(1), k -> new HashSet<>()).add(d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
        });
        List<Cohort> cohorts = new ArrayList<>();
        for (LocalDate w = first; !w.isAfter(thisWeek); w = w.plusWeeks(1)) {
            final LocalDate cw = w;
            List<String> members = signup.entrySet().stream().filter(e -> e.getValue().equals(cw)).map(Map.Entry::getKey).toList();
            long elapsed = ChronoUnit.WEEKS.between(w, thisWeek);
            List<Integer> retained = new ArrayList<>();
            for (int k = 0; k <= Math.min(elapsed, 4); k++) {
                final LocalDate target = w.plusWeeks(k);
                retained.add((int) members.stream().filter(m -> weeks.getOrDefault(m, Set.of()).contains(target)).count());
            }
            int span = retained.size();
            List<com.fuel.admin.insights.InsightsDtos.CohortMember> people = members.stream().sorted()
                    .map(m -> new com.fuel.admin.insights.InsightsDtos.CohortMember(m, names.get(m),
                            java.util.stream.IntStream.range(0, span).mapToObj(k -> weeks.getOrDefault(m, Set.of()).contains(cw.plusWeeks(k))).toList(),
                            last.get(m)))
                    .sorted(java.util.Comparator.comparing((com.fuel.admin.insights.InsightsDtos.CohortMember p) -> p.lastActive(),
                            java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                    .toList();
            cohorts.add(new Cohort(w.getDayOfMonth() + "/" + w.getMonthValue(), members.size(), retained, people));
        }
        return new RetentionResponse(Instant.now(clock), accounts, a0, a7, a30, cohorts);
    }

    // ---------------- Calidad de la IA ----------------

    public QualityResponse quality(Range range) {
        LocalDate today = ZonedDateTime.now(clock).withZoneSameInstant(zone).toLocalDate();
        Timestamp from = ts(today.minusDays(range.days() - 1L).atStartOfDay(zone).toInstant());
        Timestamp to = ts(today.plusDays(1).atStartOfDay(zone).toInstant());
        List<ActionQuality> byAction = jdbc.query(
                "SELECT action_key, count(*) AS n, count(*) FILTER (WHERE status = 'ok'), count(*) FILTER (WHERE status = 'escalated'), "
                        + "count(*) FILTER (WHERE status = 'refused'), count(*) FILTER (WHERE status = 'invalid_output'), "
                        + "count(*) FILTER (WHERE status = 'error'), round(avg(latency_ms)), "
                        + "round(percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms)) FROM fuel_llm.llm_call "
                        + "WHERE created_at >= ? AND created_at < ? AND status IN ('ok','escalated','refused','invalid_output','error') "
                        + "GROUP BY action_key ORDER BY n DESC, action_key",
                (rs, i) -> new ActionQuality(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7),
                        rs.getObject(8) == null ? null : rs.getLong(8), rs.getObject(9) == null ? null : rs.getLong(9)),
                from, to);
        long calls = byAction.stream().mapToLong(ActionQuality::calls).sum();
        long success = byAction.stream().mapToLong(a -> a.ok() + a.escalated()).sum();

        Map<String, Long> modes = new LinkedHashMap<>();
        jdbc.query("SELECT mode, count(*) FROM fuel_api.meal_analysis WHERE created_at >= ? AND created_at < ? GROUP BY mode ORDER BY count(*) DESC",
                rs -> {
                    modes.put(rs.getString(1), rs.getLong(2));
                }, from, to);
        Map<String, Object> a = jdbc.queryForMap(
                "SELECT count(*) AS n, coalesce(avg(rounds), 0) AS avg, count(*) FILTER (WHERE rounds > 2) AS over FROM fuel_api.meal_analysis "
                        + "WHERE created_at >= ? AND created_at < ?", from, to);
        long saved = count("SELECT count(*) FROM fuel_api.meal_analysis a WHERE a.created_at >= ? AND a.created_at < ? "
                + "AND EXISTS (SELECT 1 FROM fuel_api.meal m WHERE m.analysis_id = a.id AND m.deleted_at IS NULL)", from, to);
        Map<String, Long> rounds = new LinkedHashMap<>();
        for (String k : new String[] { "1", "2", "3", "4+" }) {
            rounds.put(k, 0L);
        }
        jdbc.query("SELECT CASE WHEN rounds >= 4 THEN '4+' ELSE rounds::text END, count(*) FROM fuel_api.meal_analysis "
                + "WHERE created_at >= ? AND created_at < ? GROUP BY 1", rs -> {
                    rounds.merge(rs.getString(1), rs.getLong(2), Long::sum);
                }, from, to);
        Analyses analyses = new Analyses(((Number) a.get("n")).longValue(), Math.round(((Number) a.get("avg")).doubleValue() * 10) / 10.0,
                ((Number) a.get("over")).longValue(), modes, saved, rounds);

        Map<LocalDate, long[]> perDay = new java.util.TreeMap<>();
        for (LocalDate d = today.minusDays(range.days() - 1L); !d.isAfter(today); d = d.plusDays(1)) {
            perDay.put(d, new long[2]);
        }
        jdbc.query("SELECT (created_at AT TIME ZONE ?)::date, count(*), count(*) FILTER (WHERE status IN ('refused','invalid_output','error')) "
                + "FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ? AND status IN ('ok','escalated','refused','invalid_output','error') GROUP BY 1",
                rs -> {
                    long[] v = perDay.get(rs.getDate(1).toLocalDate());
                    if (v != null) {
                        v[0] = rs.getLong(2);
                        v[1] = rs.getLong(3);
                    }
                }, zone.getId(), from, to);
        List<QualityDay> daily = perDay.entrySet().stream()
                .map(e -> new QualityDay(e.getKey().getDayOfMonth() + "/" + e.getKey().getMonthValue(), e.getValue()[0], e.getValue()[1])).toList();

        List<Problem> problems = jdbc.query(
                "SELECT c.created_at, c.action_key, c.status, c.model_name, c.user_id, c.prompt_version, u.display_name, u.email "
                        + "FROM fuel_llm.llm_call c LEFT JOIN fuel_api.app_user u ON u.id = c.user_id "
                        + "WHERE c.created_at >= ? AND c.created_at < ? AND c.status IN ('refused','invalid_output','error') "
                        + "ORDER BY c.created_at DESC LIMIT 15",
                (rs, i) -> {
                    String name = rs.getString("display_name");
                    String email = rs.getString("email");
                    return new Problem(rs.getTimestamp("created_at").toInstant(), rs.getString("action_key"), rs.getString("status"),
                            rs.getString("model_name"), rs.getString("user_id"),
                            name != null && !name.isBlank() ? name : email == null ? null : com.fuel.admin.users.UsersService.mask(email),
                            rs.getObject("prompt_version") == null ? null : rs.getInt("prompt_version"));
                }, from, to);
        return new QualityResponse(Instant.now(clock), range.code(), calls, success, calls - success, byAction, analyses, daily, problems);
    }

    // ---------------- Alertas ----------------

    public AlertsResponse alerts() {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        LocalDate today = now.toLocalDate();
        Timestamp month = ts(today.withDayOfMonth(1).atStartOfDay(zone).toInstant());
        Timestamp tomorrow = ts(today.plusDays(1).atStartOfDay(zone).toInstant());
        List<Alert> out = new ArrayList<>();

        BigDecimal spent = jdbc.queryForObject("SELECT coalesce(sum(cost_usd),0) FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ?",
                BigDecimal.class, month, tomorrow);
        List<BigDecimal> caps = jdbc.queryForList("SELECT global_monthly_usd FROM fuel_llm.llm_limits WHERE id = 1", BigDecimal.class);
        BigDecimal cap = caps.isEmpty() ? new BigDecimal("25.00") : caps.get(0);
        int pct = cap.signum() == 0 ? 0 : spent.multiply(BigDecimal.valueOf(100)).divide(cap, 0, java.math.RoundingMode.HALF_UP).intValue();
        if (pct >= 100) {
            out.add(new Alert("bad", "Tope de gasto de IA alcanzado", "Llevas " + spent.setScale(2, java.math.RoundingMode.HALF_UP) + " $ de " + cap + " $ este mes."));
        } else if (pct >= 80) {
            out.add(new Alert("warn", "El gasto de IA se acerca al tope", "Llevas el " + pct + " % del tope mensual."));
        }
        for (ActionCap c : actionCaps.actionCaps()) {
            if (c.dailyCap() > 0 && c.maxCallsToday() * 100 >= c.dailyCap() * 90L) {
                out.add(new Alert(c.maxCallsToday() >= c.dailyCap() ? "bad" : "warn", "«" + c.action() + "» llega a su tope diario",
                        "Quien más la usa lleva " + c.maxCallsToday() + " de " + c.dailyCap() + " hoy."));
            }
        }
        for (ServiceStatus s : pinger.pingAll()) {
            if ("down".equals(s.state())) {
                out.add(new Alert("bad", s.name() + " no responde", s.detail() == null ? "Sin respuesta." : s.detail()));
            }
        }
        long errors = count("SELECT count(*) FROM fuel_api.ai_request WHERE status = 'error' AND coalesce(error_code,'') <> 'ACTION_DISABLED' AND created_at >= ?",
                ts(now.toInstant().minus(1, ChronoUnit.HOURS)));
        if (errors >= 5) {
            out.add(new Alert("bad", "Muchos errores de IA en la última hora", errors + " peticiones han fallado."));
        } else if (errors > 0) {
            out.add(new Alert("warn", "Algún error de IA en la última hora", errors + (errors == 1 ? " petición ha fallado." : " peticiones han fallado.")));
        }
        for (String key : jdbc.queryForList("SELECT key FROM fuel_llm.llm_action WHERE NOT enabled ORDER BY key", String.class)) {
            out.add(new Alert("warn", "Acción pausada: " + key, "Las personas verán el aviso de mantenimiento hasta que la actives."));
        }
        long barcodes = count("SELECT count(*) FROM fuel_api.barcode_miss WHERE resolved_at IS NULL");
        if (barcodes > 0) {
            out.add(new Alert("info", "Códigos de barras sin resolver", barcodes + " esperando que alguien lea la etiqueta."));
        }
        long feedback = count("SELECT count(*) FROM fuel_api.feedback WHERE status = 'nuevo'");
        if (feedback > 0) {
            out.add(new Alert("info", "Comentarios nuevos", feedback + (feedback == 1 ? " persona te ha escrito." : " personas te han escrito.")));
        }
        return new AlertsResponse(Instant.now(clock), out,
                new EmailStatus(false, "Los avisos por correo aún no están conectados: de momento se ven aquí."));
    }

    // ---------------- Infraestructura ----------------

    public InfraResponse infra() {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        LocalDate today = now.toLocalDate();
        Timestamp month = ts(today.withDayOfMonth(1).atStartOfDay(zone).toInstant());
        Timestamp tomorrow = ts(today.plusDays(1).atStartOfDay(zone).toInstant());
        long db = count("SELECT pg_database_size(current_database())");
        Map<String, Long> schemas = new LinkedHashMap<>();
        jdbc.query("SELECT n.nspname, coalesce(sum(pg_total_relation_size(c.oid)),0) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE c.relkind = 'r' AND n.nspname IN ('fuel_api','fuel_llm') GROUP BY n.nspname ORDER BY 2 DESC", rs -> {
                    schemas.put(rs.getString(1), rs.getLong(2));
                });
        List<TableSize> tables = jdbc.query(
                "SELECT n.nspname || '.' || c.relname, pg_total_relation_size(c.oid), greatest(c.reltuples, 0)::bigint FROM pg_class c "
                        + "JOIN pg_namespace n ON n.oid = c.relnamespace WHERE c.relkind = 'r' AND n.nspname IN ('fuel_api','fuel_llm') "
                        + "ORDER BY 2 DESC LIMIT 8",
                (rs, i) -> new TableSize(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        Integer connections;
        try {
            connections = jdbc.queryForObject("SELECT count(*)::int FROM pg_stat_activity WHERE datname = current_database()", Integer.class);
        } catch (RuntimeException e) {
            connections = null;
        }
        BigDecimal ai = jdbc.queryForObject("SELECT coalesce(sum(cost_usd),0) FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ?",
                BigDecimal.class, month, tomorrow);
        return new InfraResponse(Instant.now(clock), db, dbLimitBytes, schemas, tables, connections, ai.doubleValue(), pinger.pingAll(), false);
    }
}
