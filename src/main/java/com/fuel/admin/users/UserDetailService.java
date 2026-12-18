package com.fuel.admin.users;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.users.UserDetailDtos.Activity;
import com.fuel.admin.users.UserDetailDtos.Ai;
import com.fuel.admin.users.UserDetailDtos.UserDetail;

/** Ficha de una persona: cuenta, actividad en recuentos y uso de IA con sus topes. Solo lectura, correo enmascarado. */
@Service
public class UserDetailService {

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public UserDetailService(JdbcTemplate jdbc, Clock clock, AdminProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone());
    }

    private long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    public UserDetail detail(UUID id) {
        List<UserDetail> rows = jdbc.query(
                "SELECT u.id, u.display_name, u.email, u.role, u.status, u.created_at, u.last_login_at, "
                        + "(SELECT goal FROM fuel_api.goal gl WHERE gl.user_id = u.id AND gl.valid_to IS NULL LIMIT 1) AS goal "
                        + "FROM fuel_api.app_user u WHERE u.id = ? AND u.deleted_at IS NULL AND u.status <> 'deleted'",
                (rs, i) -> {
                    Timestamp login = rs.getTimestamp("last_login_at");
                    return new UserDetail(rs.getString("id"), rs.getString("display_name"), UsersService.mask(rs.getString("email")), rs.getString("role"),
                            rs.getString("status"), rs.getString("goal"), rs.getTimestamp("created_at").toInstant(),
                            login == null ? null : login.toInstant(), 0, null, null);
                }, id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No encuentro a esta persona");
        }
        UserDetail u = rows.get(0);
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        LocalDate today = now.toLocalDate();
        Timestamp month = Timestamp.from(today.withDayOfMonth(1).atStartOfDay(zone).toInstant());
        Timestamp tomorrow = Timestamp.from(today.plusDays(1).atStartOfDay(zone).toInstant());
        Timestamp dayStart = Timestamp.from(today.atStartOfDay(zone).toInstant());

        long sessions = count("SELECT count(*) FROM fuel_api.refresh_token WHERE user_id = ? AND revoked_at IS NULL AND expires_at > ?",
                id, Timestamp.from(Instant.now(clock)));
        Activity activity = new Activity(
                count("SELECT count(*) FROM fuel_api.meal WHERE user_id = ? AND deleted_at IS NULL", id),
                count("SELECT count(*) FROM fuel_api.workout WHERE user_id = ? AND deleted_at IS NULL", id),
                count("SELECT count(*) FROM fuel_api.weight_entry WHERE user_id = ?", id),
                count("SELECT count(*) FROM fuel_api.meal_analysis WHERE user_id = ?", id),
                count("SELECT count(*) FROM fuel_api.chat_message cm JOIN fuel_api.chat_conversation c ON c.id = cm.conversation_id WHERE c.user_id = ?", id));

        BigDecimal cost = jdbc.queryForObject("SELECT coalesce(sum(cost_usd),0) FROM fuel_llm.llm_call WHERE user_id = ? AND created_at >= ? AND created_at < ?",
                BigDecimal.class, id, month, tomorrow);
        long callsMonth = count("SELECT count(*) FROM fuel_llm.llm_call WHERE user_id = ? AND created_at >= ? AND created_at < ?", id, month, tomorrow);
        long callsToday = count("SELECT count(*) FROM fuel_llm.llm_call WHERE user_id = ? AND created_at >= ? AND created_at < ?", id, dayStart, tomorrow);
        List<BigDecimal[]> defaults = jdbc.query("SELECT default_monthly_usd, default_daily_calls FROM fuel_llm.llm_limits WHERE id = 1",
                (rs, i) -> new BigDecimal[] { rs.getBigDecimal(1), BigDecimal.valueOf(rs.getInt(2)) });
        BigDecimal defMonthly = defaults.isEmpty() ? new BigDecimal("3.00") : defaults.get(0)[0];
        int defDaily = defaults.isEmpty() ? 60 : defaults.get(0)[1].intValue();
        List<Ai> own = jdbc.query("SELECT monthly_usd, daily_calls, blocked, blocked_reason FROM fuel_llm.llm_user_limit WHERE user_id = ?",
                (rs, i) -> {
                    BigDecimal m = rs.getBigDecimal(1);
                    Integer d = (Integer) rs.getObject(2);
                    return new Ai(callsMonth, cost, callsToday, m != null ? m : defMonthly, d != null ? d : defDaily,
                            m != null || d != null, rs.getBoolean(3), rs.getString(4));
                }, id);
        Ai ai = own.isEmpty() ? new Ai(callsMonth, cost, callsToday, defMonthly, defDaily, false, false, null) : own.get(0);
        return new UserDetail(u.userId(), u.name(), u.email(), u.role(), u.accountStatus(), u.goal(), u.createdAt(), u.lastLogin(), sessions, activity, ai);
    }
}
