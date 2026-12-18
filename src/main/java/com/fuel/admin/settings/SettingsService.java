package com.fuel.admin.settings;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fuel.admin.settings.SettingsDtos.Access;
import com.fuel.admin.settings.SettingsDtos.ActionChange;
import com.fuel.admin.settings.SettingsDtos.ActionRow;
import com.fuel.admin.settings.SettingsDtos.Done;
import com.fuel.admin.settings.SettingsDtos.Limits;
import com.fuel.admin.settings.SettingsDtos.UserLimitsChange;
import com.fuel.admin.settings.SettingsDtos.LimitsChange;
import com.fuel.admin.settings.SettingsDtos.ModelRow;
import com.fuel.admin.settings.SettingsDtos.PromptRow;
import com.fuel.admin.settings.SettingsDtos.SettingsResponse;

/**
 * Pestaña Ajustes. Lee de la base (solo lectura) y escribe SIEMPRE a través del admin de fuel-llm. Cada cambio se
 * deja en el log con quién lo hizo, el valor anterior y el nuevo.
 */
@Service
public class SettingsService {

    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final LlmAdminClient llm;

    public SettingsService(JdbcTemplate jdbc, Clock clock, LlmAdminClient llm) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.llm = llm;
    }

    public SettingsResponse settings() {
        List<ActionRow> actions = jdbc.query(
                "SELECT a.key, m.model_name AS model, fm.model_name AS fb, a.effort, a.max_tokens, a.daily_per_user, a.enabled, a.system_job, "
                        + "a.model_id, a.fallback_model_id "
                        + "FROM fuel_llm.llm_action a JOIN fuel_llm.llm_model m ON m.id = a.model_id "
                        + "LEFT JOIN fuel_llm.llm_model fm ON fm.id = a.fallback_model_id ORDER BY a.key",
                (rs, i) -> new ActionRow(rs.getString("key"), rs.getString("model"), rs.getString("fb"), rs.getString("effort"),
                        rs.getInt("max_tokens"), (Integer) rs.getObject("daily_per_user"), rs.getBoolean("enabled"),
                        rs.getBoolean("system_job"), rs.getString("model_id"), rs.getString("fallback_model_id")));
        List<Limits> limitRows = jdbc.query(
                "SELECT global_monthly_usd, default_monthly_usd, default_daily_calls, updated_at FROM fuel_llm.llm_limits WHERE id = 1",
                (rs, i) -> new Limits(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getInt(3),
                        rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant()));
        // Sin fila (migración a medias) se muestran los valores de fábrica de la V10 en vez de caerse.
        Limits limits = limitRows.isEmpty() ? new Limits(new java.math.BigDecimal("25.00"), new java.math.BigDecimal("3.00"), 60, null) : limitRows.get(0);
        List<PromptRow> prompts = jdbc.query(
                "SELECT a.key, (SELECT p.version FROM fuel_llm.llm_prompt p WHERE p.action_key = a.key AND p.active) AS v, "
                        + "(SELECT count(*) FROM fuel_llm.llm_prompt p WHERE p.action_key = a.key) AS n, "
                        + "(SELECT p.note FROM fuel_llm.llm_prompt p WHERE p.action_key = a.key AND p.active) AS note "
                        + "FROM fuel_llm.llm_action a ORDER BY a.key",
                (rs, i) -> new PromptRow(rs.getString("key"), (Integer) rs.getObject("v"), rs.getInt("n"), rs.getString("note")));
        List<ModelRow> models = jdbc.query(
                "SELECT id, model_name, input_usd_mtok, output_usd_mtok, cache_read_usd_mtok, supports_images FROM fuel_llm.llm_model "
                        + "WHERE enabled ORDER BY model_name",
                (rs, i) -> new ModelRow(rs.getString(1), rs.getString(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBoolean(6)));
        Timestamp now = Timestamp.from(Instant.now(clock));
        Timestamp d30 = Timestamp.from(Instant.now(clock).minusSeconds(30L * 86400));
        Access access = new Access(
                count("SELECT count(*) FROM fuel_api.invite_code WHERE used_count < max_uses AND (expires_at IS NULL OR expires_at > ?)", now),
                count("SELECT coalesce(sum(used_count),0) FROM fuel_api.invite_code"),
                count("SELECT coalesce(sum(max_uses),0) FROM fuel_api.invite_code"),
                count("SELECT count(*) FROM fuel_api.app_user WHERE status = 'active' AND deleted_at IS NULL"),
                count("SELECT count(*) FROM fuel_api.app_user WHERE status = 'active' AND deleted_at IS NULL AND last_login_at >= ?", d30),
                count("SELECT count(*) FROM fuel_llm.llm_user_limit WHERE blocked"));
        return new SettingsResponse(Instant.now(clock), llm.configured(), actions, limits, prompts, models, access);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    public Done changeLimits(String who, LimitsChange in) {
        Limits before = settings().limits();
        Map<String, Object> body = new HashMap<>();
        body.put("globalMonthlyUsd", in.globalMonthlyUsd());
        body.put("defaultMonthlyUsd", in.defaultMonthlyUsd());
        body.put("defaultDailyCalls", in.defaultDailyCalls());
        Map<String, Object> after = llm.putLimits(body);
        log.info("AJUSTES {}: topes por defecto {} → {}", who, before, after);
        return new Done("limits", before, after);
    }

    /** Cambia solo el tope diario y si está activa; el resto de la acción se conserva tal cual la devuelve fuel-llm. */
    public Done changeAction(String who, String key, ActionChange in) {
        Map<String, Object> current = llm.actions().stream().filter(a -> key.equals(a.get("key"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Acción desconocida"));
        Map<String, Object> before = new java.util.LinkedHashMap<>();
        before.put("dailyPerUser", Objects.toString(current.get("dailyPerUser"), "sin tope"));
        before.put("enabled", current.get("enabled"));
        before.put("modelId", current.get("modelId"));
        before.put("fallbackModelId", Objects.toString(current.get("fallbackModelId"), "ninguna"));
        before.put("effort", Objects.toString(current.get("effort"), "—"));
        before.put("maxTokens", current.get("maxTokens"));
        Map<String, Object> body = new HashMap<>(current);
        body.remove("key");
        body.remove("activePromptVersion");
        body.remove("updatedAt");
        body.put("dailyPerUser", in.dailyPerUser());
        body.put("enabled", in.enabled());
        // Modelo, reserva, effort y máx. tokens solo cambian si llegan; null = se quedan como están
        if (in.modelId() != null && !in.modelId().isBlank()) {
            body.put("modelId", in.modelId());
        }
        if (in.fallbackModelId() != null) {
            body.put("fallbackModelId", in.fallbackModelId().isBlank() ? null : in.fallbackModelId());
        }
        if (in.effort() != null) {
            body.put("effort", in.effort());
        }
        if (in.maxTokens() != null) {
            body.put("maxTokens", in.maxTokens());
        }
        Map<String, Object> after = llm.putAction(key, body);
        log.info("AJUSTES {}: acción {} {} → {}", who, key, before, body);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("dailyPerUser", Objects.toString(after.get("dailyPerUser"), "sin tope"));
        out.put("enabled", after.get("enabled"));
        out.put("modelId", after.get("modelId"));
        out.put("fallbackModelId", Objects.toString(after.get("fallbackModelId"), "ninguna"));
        out.put("effort", Objects.toString(after.get("effort"), "—"));
        out.put("maxTokens", after.get("maxTokens"));
        return new Done("action:" + key, before, out);
    }

    /** Topes propios de una persona (null = los de por defecto); si estaba pausada, sigue pausada. */
    public Done changeUserLimits(String who, String userId, UserLimitsChange in) {
        Map<String, Object> current = llm.userLimit(userId);
        Map<String, Object> body = new HashMap<>();
        body.put("monthlyUsd", in.monthlyUsd());
        body.put("dailyCalls", in.dailyCalls());
        body.put("blocked", current.get("blocked"));
        body.put("blockedReason", current.get("blockedReason"));
        Map<String, Object> after = llm.putUserLimit(userId, body);
        log.info("AJUSTES {}: topes propios del usuario {} {}/{} → {}/{}", who, userId, current.get("monthlyUsd"), current.get("dailyCalls"),
                after.get("monthlyUsd"), after.get("dailyCalls"));
        return new Done("userLimits:" + userId, Map.of("monthlyUsd", String.valueOf(current.get("monthlyUsd")), "dailyCalls", String.valueOf(current.get("dailyCalls"))),
                Map.of("monthlyUsd", String.valueOf(after.get("monthlyUsd")), "dailyCalls", String.valueOf(after.get("dailyCalls"))));
    }

    /** Bloquear o devolver la IA a un usuario; sus topes propios se conservan. */
    public Done changeBlock(String who, String userId, boolean blocked) {
        Map<String, Object> current = llm.userLimit(userId);
        Map<String, Object> body = new HashMap<>();
        body.put("monthlyUsd", current.get("monthlyUsd"));
        body.put("dailyCalls", current.get("dailyCalls"));
        body.put("blocked", blocked);
        body.put("blockedReason", blocked ? "Pausado desde el panel" : null);
        Map<String, Object> after = llm.putUserLimit(userId, body);
        log.info("AJUSTES {}: IA del usuario {} bloqueada {} → {}", who, userId, current.get("blocked"), blocked);
        return new Done("block:" + userId, Map.of("blocked", current.get("blocked")), Map.of("blocked", after.get("blocked")));
    }
}
