package com.fuel.admin.users;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.now.Range;
import com.fuel.admin.users.UsersDtos.Ai;
import com.fuel.admin.users.UsersDtos.Features;
import com.fuel.admin.users.UsersDtos.Funnel;
import com.fuel.admin.users.UsersDtos.Goals;
import com.fuel.admin.users.UsersDtos.Health;
import com.fuel.admin.users.UsersDtos.Kpis;
import com.fuel.admin.users.UsersDtos.Series;
import com.fuel.admin.users.UsersDtos.UserRow;
import com.fuel.admin.users.UsersDtos.UsersResponse;

/**
 * Pestaña Usuarios: cómo va Fuel en total y una fila por cuenta. Solo recuentos: nunca el contenido de chats, fotos ni
 * notas, y el correo sale enmascarado (primera letra y nada del dominio).
 */
@Service
public class UsersService {

    private static final int MAX_ROWS = 50;
    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("d/M");
    /** Cuenta «viva»: activa y sin borrar. */
    private static final String LIVE = "u.status = 'active' AND u.deleted_at IS NULL";
    /** Días de la semana pasada con comidas para considerar a alguien usuario habitual. */
    private static final int REGULAR_DAYS = 5;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public UsersService(JdbcTemplate jdbc, Clock clock, AdminProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone());
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private Timestamp start(LocalDate d) {
        return Timestamp.from(d.atStartOfDay(zone).toInstant());
    }

    public UsersResponse users(Range range) {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        Timestamp tomorrow = start(today.plusDays(1));
        Timestamp d7 = start(today.minusDays(6)), d30 = start(today.minusDays(29)), month = start(today.withDayOfMonth(1));
        Date day7 = Date.valueOf(today.minusDays(6)), day30 = Date.valueOf(today.minusDays(29));

        // actividad = registrar una comida, pedir algo a la IA o entrar
        String activeIn = "SELECT DISTINCT user_id FROM ("
                + " SELECT user_id FROM fuel_api.meal WHERE deleted_at IS NULL AND date >= ?"
                + " UNION ALL SELECT user_id FROM fuel_api.meal_analysis WHERE created_at >= ?"
                + " UNION ALL SELECT id FROM fuel_api.app_user WHERE last_login_at >= ?) a";
        int active7 = count("SELECT count(*) FROM (" + activeIn + ") x JOIN fuel_api.app_user u ON u.id = x.user_id WHERE " + LIVE,
                day7, d7, d7);
        int active30 = count("SELECT count(*) FROM (" + activeIn + ") x JOIN fuel_api.app_user u ON u.id = x.user_id WHERE " + LIVE,
                day30, d30, d30);
        int regulars = count("SELECT count(*) FROM (SELECT m.user_id FROM fuel_api.meal m JOIN fuel_api.app_user u ON u.id = m.user_id "
                + "WHERE " + LIVE + " AND m.deleted_at IS NULL AND m.date >= ? GROUP BY m.user_id HAVING count(DISTINCT m.date) >= ?) r",
                day7, REGULAR_DAYS);
        int accounts = count("SELECT count(*) FROM fuel_api.app_user u WHERE u.deleted_at IS NULL AND u.status <> 'deleted'");
        int live = count("SELECT count(*) FROM fuel_api.app_user u WHERE " + LIVE);
        int deleted = count("SELECT count(*) FROM fuel_api.app_user u WHERE u.deleted_at IS NOT NULL OR u.status = 'deleted'");
        int admins = count("SELECT count(*) FROM fuel_api.app_user u WHERE u.role = 'admin' AND " + LIVE);
        int signups30 = count("SELECT count(*) FROM fuel_api.app_user u WHERE u.created_at >= ?", d30);
        int invTotal = count("SELECT count(*) FROM fuel_api.invite_code");
        int invFree = count("SELECT count(*) FROM fuel_api.invite_code WHERE used_count < max_uses AND (expires_at IS NULL OR expires_at > ?)",
                Timestamp.from(Instant.now(clock)));
        Kpis kpis = new Kpis(accounts, live, deleted, admins, active7, active30, signups30, invFree, invTotal, regulars,
                count("SELECT count(DISTINCT w.user_id) FROM fuel_api.workout w JOIN fuel_api.app_user u ON u.id = w.user_id WHERE " + LIVE
                        + " AND w.deleted_at IS NULL AND w.date >= ?", day7),
                count("SELECT count(*) FROM fuel_api.workout w JOIN fuel_api.app_user u ON u.id = w.user_id WHERE " + LIVE
                        + " AND w.deleted_at IS NULL AND w.date >= ?", day7));

        // serie diaria: 7 días (hoy y 7 días) o 30
        int days = range == Range.DAYS_30 ? 30 : 7;
        List<String> labels = new ArrayList<>();
        List<Integer> act = new ArrayList<>(), sign = new ArrayList<>();
        for (int i = days - 1; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            labels.add(LABEL.format(d));
            act.add(count("SELECT count(DISTINCT a.user_id) FROM (SELECT user_id FROM fuel_api.meal WHERE deleted_at IS NULL AND date = ? "
                    + "UNION ALL SELECT user_id FROM fuel_api.meal_analysis WHERE created_at >= ? AND created_at < ?) a "
                    + "JOIN fuel_api.app_user u ON u.id = a.user_id WHERE " + LIVE,
                    Date.valueOf(d), start(d), start(d.plusDays(1))));
            sign.add(count("SELECT count(*) FROM fuel_api.app_user WHERE created_at >= ? AND created_at < ?", start(d), start(d.plusDays(1))));
        }

        Map<String, Integer> g = new LinkedHashMap<>();
        jdbc.query("SELECT goal, count(*) FROM fuel_api.goal gl JOIN fuel_api.app_user u ON u.id = gl.user_id "
                + "WHERE gl.valid_to IS NULL AND " + LIVE + " GROUP BY goal", rs -> {
            g.put(rs.getString(1), rs.getInt(2));
        });
        Goals goals = new Goals(g.getOrDefault("def", 0), g.getOrDefault("vol", 0), g.getOrDefault("man", 0));

        String liveUsers = " FROM fuel_api.app_user u WHERE " + LIVE;
        Funnel funnel = new Funnel(live,
                count("SELECT count(*)" + liveUsers + " AND EXISTS (SELECT 1 FROM fuel_api.meal m WHERE m.user_id = u.id AND m.deleted_at IS NULL)"),
                count("SELECT count(*)" + liveUsers + " AND EXISTS (SELECT 1 FROM fuel_api.chat_conversation c WHERE c.user_id = u.id)"),
                count("SELECT count(*)" + liveUsers + " AND (SELECT count(DISTINCT m.date) FROM fuel_api.meal m WHERE m.user_id = u.id AND m.deleted_at IS NULL) >= ?",
                        REGULAR_DAYS));
        Features features = new Features(live,
                funnel.loggedMeal(),
                count("SELECT count(*)" + liveUsers + " AND EXISTS (SELECT 1 FROM fuel_api.chat_message cm JOIN fuel_api.chat_conversation c ON c.id = cm.conversation_id WHERE c.user_id = u.id AND cm.role = 'user')"),
                count("SELECT count(*)" + liveUsers + " AND EXISTS (SELECT 1 FROM fuel_api.meal_analysis a WHERE a.user_id = u.id)"),
                count("SELECT count(*)" + liveUsers + " AND EXISTS (SELECT 1 FROM fuel_api.workout w WHERE w.user_id = u.id AND w.deleted_at IS NULL)"),
                count("SELECT count(*)" + liveUsers + " AND EXISTS (SELECT 1 FROM fuel_api.saved_dish s WHERE s.user_id = u.id)"),
                count("SELECT count(*)" + liveUsers + " AND (EXISTS (SELECT 1 FROM fuel_api.fasting_session f WHERE f.user_id = u.id) OR EXISTS (SELECT 1 FROM fuel_api.meal_plan p WHERE p.user_id = u.id))"));

        Map<String, Long> sources = new LinkedHashMap<>();
        jdbc.query("SELECT source, count(*) FROM fuel_api.meal WHERE deleted_at IS NULL GROUP BY source ORDER BY count(*) DESC",
                rs -> {
                    sources.put(rs.getString(1), rs.getLong(2));
                });

        BigDecimal spent = jdbc.queryForObject("SELECT coalesce(sum(cost_usd),0) FROM fuel_llm.llm_call WHERE created_at >= ? AND created_at < ?",
                BigDecimal.class, month, tomorrow);
        List<BigDecimal> caps = jdbc.queryForList("SELECT global_monthly_usd FROM fuel_llm.llm_limits WHERE id = 1", BigDecimal.class);
        BigDecimal cap = caps.isEmpty() ? new BigDecimal("25.00") : caps.get(0);
        int withAi = count("SELECT count(DISTINCT user_id) FROM fuel_llm.llm_call WHERE user_id IS NOT NULL AND created_at >= ? AND created_at < ? AND cost_usd > 0",
                month, tomorrow);
        int blocked = count("SELECT count(*) FROM fuel_llm.llm_user_limit WHERE blocked");
        BigDecimal avg = withAi == 0 ? BigDecimal.ZERO : spent.divide(BigDecimal.valueOf(withAi), 6, java.math.RoundingMode.HALF_UP);
        Ai ai = new Ai(spent, cap, withAi, blocked, avg);

        Health health = new Health(
                count("SELECT count(*)" + liveUsers + " AND EXISTS (SELECT 1 FROM fuel_api.weight_entry w WHERE w.user_id = u.id AND w.date >= ?)", day7),
                count("SELECT count(*)" + liveUsers + " AND NOT EXISTS (SELECT 1 FROM fuel_api.goal gl WHERE gl.user_id = u.id AND gl.valid_to IS NULL)"),
                live - active7,
                count("SELECT count(*) FROM fuel_api.feedback WHERE status = 'nuevo'"));

        List<UserRow> rows = jdbc.query(
                "SELECT u.id, u.display_name, u.email, u.role, u.last_login_at, "
                        + "(SELECT goal FROM fuel_api.goal gl WHERE gl.user_id = u.id AND gl.valid_to IS NULL LIMIT 1) AS goal, "
                        + "(SELECT count(*) FROM fuel_api.meal m WHERE m.user_id = u.id AND m.deleted_at IS NULL AND m.date >= ?) AS meals7, "
                        + "(SELECT count(*) FROM fuel_llm.llm_call c WHERE c.user_id = u.id AND c.created_at >= ? AND c.created_at < ?) AS calls, "
                        + "(SELECT coalesce(sum(c.cost_usd),0) FROM fuel_llm.llm_call c WHERE c.user_id = u.id AND c.created_at >= ? AND c.created_at < ?) AS cost, "
                        + "(SELECT count(*) FROM fuel_api.workout wk WHERE wk.user_id = u.id AND wk.deleted_at IS NULL AND wk.date >= ?) AS workouts7, "
                        + "coalesce((SELECT l.blocked FROM fuel_llm.llm_user_limit l WHERE l.user_id = u.id), false) AS blocked "
                        + "FROM fuel_api.app_user u WHERE u.deleted_at IS NULL AND u.status <> 'deleted' "
                        + "ORDER BY u.last_login_at DESC NULLS LAST, u.created_at DESC LIMIT " + MAX_ROWS,
                (rs, i) -> {
                    Timestamp login = rs.getTimestamp("last_login_at");
                    long meals7 = rs.getLong("meals7"), calls = rs.getLong("calls");
                    boolean blk = rs.getBoolean("blocked");
                    boolean recent = login != null && !login.before(d7);
                    String status = blk ? "bloqueado" : (meals7 == 0 && calls == 0 && !recent) ? "sin uso" : "ok";
                    return new UserRow(rs.getString("id"), rs.getString("display_name"), mask(rs.getString("email")), rs.getString("role"), rs.getString("goal"),
                            login == null ? null : login.toInstant(), meals7, calls, rs.getBigDecimal("cost"), status, rs.getLong("workouts7"));
                }, day7, month, tomorrow, month, tomorrow, day7);

        return new UsersResponse(Instant.now(clock), range.code(), kpis, new Series(labels, act, sign), goals, funnel, features,
                sources, ai, health, rows);
    }

    /** «jorge@gmail.com» → «j***@…»: ni el resto del nombre ni el dominio. */
    public static String mask(String email) {
        if (email == null || email.isBlank()) {
            return "***";
        }
        return email.charAt(0) + "***@…";
    }
}
