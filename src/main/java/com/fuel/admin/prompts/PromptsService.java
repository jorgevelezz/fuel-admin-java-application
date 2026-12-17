package com.fuel.admin.prompts;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.now.Range;
import com.fuel.admin.prompts.PromptsDtos.ActionConfig;
import com.fuel.admin.prompts.PromptsDtos.Escalation;
import com.fuel.admin.prompts.PromptsDtos.Kpis;
import com.fuel.admin.prompts.PromptsDtos.PromptVersions;
import com.fuel.admin.prompts.PromptsDtos.PromptsResponse;
import com.fuel.admin.prompts.PromptsDtos.SpendSlice;
import com.fuel.admin.prompts.PromptsDtos.VersionPerf;

/**
 * Pestaña Prompts: cómo rinde cada versión de prompt y cuándo se usa el modelo caro. Solo lectura, y sin el texto de
 * los prompts (solo versión, fecha y configuración de la acción).
 */
@Service
public class PromptsService {

    private static final String OTHER = "otras";
    private static final int TOP_SLICES = 3;
    private static final String ERRORS = "('error','refused','invalid_output','blocked')";

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public PromptsService(JdbcTemplate jdbc, Clock clock, AdminProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone());
    }

    public PromptsResponse prompts(Range range) {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        Timestamp from = Timestamp.from(today.minusDays(range.days() - 1L).atStartOfDay(zone).toInstant());
        Timestamp to = Timestamp.from(today.plusDays(1).atStartOfDay(zone).toInstant());

        List<VersionPerf> perf = jdbc.query(
                "SELECT c.action_key, c.prompt_version, c.model_name, count(*) AS calls, coalesce(sum(c.cost_usd),0) AS cost, "
                        + "round(avg(c.latency_ms)) AS lat, count(*) FILTER (WHERE c.status IN " + ERRORS + ") AS errs, "
                        + "coalesce(bool_or(p.active), false) AS active FROM fuel_llm.llm_call c "
                        + "LEFT JOIN fuel_llm.llm_prompt p ON p.action_key = c.action_key AND p.version = c.prompt_version "
                        + "WHERE c.created_at >= ? AND c.created_at < ? GROUP BY c.action_key, c.prompt_version, c.model_name "
                        + "ORDER BY c.action_key, c.prompt_version DESC NULLS LAST, c.model_name",
                (rs, i) -> new VersionPerf(rs.getString("action_key"), (Integer) rs.getObject("prompt_version"),
                        rs.getBoolean("active"), rs.getString("model_name"), rs.getLong("calls"),
                        rs.getBigDecimal("cost"), rs.getObject("lat") == null ? null : rs.getLong("lat"), rs.getLong("errs")),
                from, to);

        List<ActionConfig> actions = jdbc.query(
                "SELECT a.key, m.model_name AS model, em.model_name AS esc, a.escalate_field, "
                        + "array_to_string(a.escalate_values, ',') AS esc_values, fm.model_name AS fb, a.max_tokens, a.effort, "
                        + "a.daily_per_user, a.system_job FROM fuel_llm.llm_action a "
                        + "JOIN fuel_llm.llm_model m ON m.id = a.model_id "
                        + "LEFT JOIN fuel_llm.llm_model em ON em.id = a.escalate_model_id "
                        + "LEFT JOIN fuel_llm.llm_model fm ON fm.id = a.fallback_model_id WHERE a.enabled ORDER BY a.key",
                (rs, i) -> new ActionConfig(rs.getString("key"), rs.getString("model"), rs.getString("esc"),
                        rs.getString("esc") == null ? null : rs.getString("escalate_field") + " = " + rs.getString("esc_values"),
                        rs.getString("fb"), rs.getInt("max_tokens"), rs.getString("effort"),
                        (Integer) rs.getObject("daily_per_user"), rs.getBoolean("system_job")));

        List<PromptVersions> versions = jdbc.query(
                "SELECT a.key, (SELECT p.version FROM fuel_llm.llm_prompt p WHERE p.action_key = a.key AND p.active) AS active_v, "
                        + "(SELECT count(*) FROM fuel_llm.llm_prompt p WHERE p.action_key = a.key) AS n, "
                        + "(SELECT p.created_at FROM fuel_llm.llm_prompt p WHERE p.action_key = a.key AND p.active) AS created "
                        + "FROM fuel_llm.llm_action a WHERE a.enabled ORDER BY a.key",
                (rs, i) -> {
                    Timestamp created = rs.getTimestamp("created");
                    return new PromptVersions(rs.getString("key"), (Integer) rs.getObject("active_v"), rs.getInt("n"),
                            created == null ? null : created.toInstant());
                });

        long inputTokens = 0, cacheTokens = 0, sonnetCalls = 0, totalCalls = 0;
        BigDecimal sonnetCost = BigDecimal.ZERO, totalCost = BigDecimal.ZERO;
        for (VersionPerf v : perf) {
            totalCalls += v.calls();
            totalCost = totalCost.add(v.costUsd());
            if (v.model() != null && v.model().toLowerCase().contains("sonnet")) {
                sonnetCalls += v.calls();
                sonnetCost = sonnetCost.add(v.costUsd());
            }
        }
        long[] tokens = jdbc.queryForObject(
                "SELECT coalesce(sum(input_tokens),0), coalesce(sum(cache_read_tokens),0) FROM fuel_llm.llm_call "
                        + "WHERE created_at >= ? AND created_at < ?",
                (rs, i) -> new long[] {rs.getLong(1), rs.getLong(2)}, from, to);
        inputTokens = tokens[0];
        cacheTokens = tokens[1];

        int totalVersions = versions.stream().mapToInt(PromptVersions::versions).sum();
        int escalating = (int) actions.stream().filter(a -> a.escalateModel() != null).count();
        Kpis kpis = new Kpis(actions.size(), totalVersions, escalating, sonnetCalls, pct(sonnetCalls, totalCalls),
                pct(sonnetCost, totalCost), inputTokens, cacheTokens);

        return new PromptsResponse(Instant.now(clock), range.code(), kpis, perf, spend(perf), actions,
                escalation(from, to), versions);
    }

    /** Las 3 versiones que más gastan y «otras». */
    private static List<SpendSlice> spend(List<VersionPerf> perf) {
        List<SpendSlice> all = new ArrayList<>();
        for (VersionPerf v : perf) {
            String label = v.action() + (v.version() == null ? "" : " v" + v.version());
            SpendSlice same = all.stream().filter(s -> s.label().equals(label)).findFirst().orElse(null);
            if (same == null) {
                all.add(new SpendSlice(label, v.costUsd()));
            } else {
                all.set(all.indexOf(same), new SpendSlice(label, same.costUsd().add(v.costUsd())));
            }
        }
        all.sort((a, b) -> b.costUsd().compareTo(a.costUsd()));
        List<SpendSlice> out = new ArrayList<>(all.subList(0, Math.min(TOP_SLICES, all.size())));
        BigDecimal rest = all.stream().skip(TOP_SLICES).map(SpendSlice::costUsd).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (rest.signum() > 0) {
            out.add(new SpendSlice(OTHER, rest));
        }
        return out;
    }

    /** En las acciones que pueden subir de modelo: cuántas se resolvieron con el barato y cuántas escalaron. */
    private Escalation escalation(Timestamp from, Timestamp to) {
        return jdbc.queryForObject(
                "SELECT count(*) FILTER (WHERE c.status = 'ok' AND c.model_name = bm.model_name), "
                        + "count(*) FILTER (WHERE c.status = 'escalated'), "
                        + "coalesce(sum(c.cost_usd) FILTER (WHERE c.model_name = em.model_name), 0) "
                        + "FROM fuel_llm.llm_call c JOIN fuel_llm.llm_action a ON a.key = c.action_key "
                        + "JOIN fuel_llm.llm_model bm ON bm.id = a.model_id JOIN fuel_llm.llm_model em ON em.id = a.escalate_model_id "
                        + "WHERE c.created_at >= ? AND c.created_at < ?",
                (rs, i) -> new Escalation(rs.getLong(1), rs.getLong(2), rs.getBigDecimal(3)), from, to);
    }

    private static int pct(long part, long whole) {
        return whole == 0 ? 0 : (int) Math.round(part * 100.0 / whole);
    }

    private static int pct(BigDecimal part, BigDecimal whole) {
        return whole.signum() == 0 ? 0 : part.multiply(BigDecimal.valueOf(100)).divide(whole, 0, java.math.RoundingMode.HALF_UP).intValue();
    }
}
