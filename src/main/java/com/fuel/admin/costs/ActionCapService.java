package com.fuel.admin.costs;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.costs.CostsDtos.ActionCap;

/**
 * Cuánto se acerca cada acción a su tope diario por usuario (fuel_llm.llm_action.daily_per_user): para cada acción
 * con tope, las llamadas de hoy del usuario que más lleva. Cuenta los mismos estados que el llm-manager al aplicar el
 * tope (ok, error, refused, invalid_output). Sin identificar a nadie.
 */
@Service
public class ActionCapService {

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public ActionCapService(JdbcTemplate jdbc, Clock clock, AdminProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone());
    }

    public List<ActionCap> actionCaps() {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        Timestamp from = Timestamp.from(today.atStartOfDay(zone).toInstant());
        Timestamp to = Timestamp.from(today.plusDays(1).atStartOfDay(zone).toInstant());
        return jdbc.query(
                "SELECT a.key, a.daily_per_user, coalesce(max(u.n), 0) AS used FROM fuel_llm.llm_action a "
                        + "LEFT JOIN (SELECT action_key, user_id, count(*) AS n FROM fuel_llm.llm_call "
                        + " WHERE created_at >= ? AND created_at < ? AND user_id IS NOT NULL "
                        + " AND status IN ('ok','error','refused','invalid_output') GROUP BY action_key, user_id) u "
                        + "ON u.action_key = a.key WHERE a.daily_per_user IS NOT NULL AND a.enabled "
                        + "GROUP BY a.key, a.daily_per_user ORDER BY a.key",
                (rs, i) -> new ActionCap(rs.getString("key"), rs.getInt("daily_per_user"), rs.getLong("used")), from, to);
    }
}
