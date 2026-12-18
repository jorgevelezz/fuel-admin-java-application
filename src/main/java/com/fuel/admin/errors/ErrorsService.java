package com.fuel.admin.errors;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.errors.ErrorsDtos.ActionLatency;
import com.fuel.admin.errors.ErrorsDtos.ByDay;
import com.fuel.admin.errors.ErrorsDtos.CodeCount;
import com.fuel.admin.errors.ErrorsDtos.ErrorsResponse;
import com.fuel.admin.errors.ErrorsDtos.Inbox;
import com.fuel.admin.errors.ErrorsDtos.Kpis;
import com.fuel.admin.errors.ErrorsDtos.LastError;
import com.fuel.admin.errors.ErrorsDtos.RecentError;
import com.fuel.admin.now.Range;

/**
 * Datos de la pestaña «Errores»: peticiones a la IA que fallaron (fuel_api.ai_request con status 'error'), por
 * código y día, más la bandeja de cosas por revisar (comentarios nuevos, códigos de barras sin resolver).
 * Solo códigos y recuentos: no se lee el texto de los comentarios ni de los errores.
 */
@Service
public class ErrorsService {

    private static final String PROVIDER_ERROR = "PROVIDER_ERROR";
    private static final String UNKNOWN = "SIN_CODIGO";

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public ErrorsService(JdbcTemplate jdbc, Clock clock, AdminProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone());
    }

    public ErrorsResponse errors(Range range) {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        LocalDate today = now.toLocalDate();
        LocalDate first = today.minusDays(range.days() - 1L);
        Timestamp from = ts(first.atStartOfDay(zone).toInstant());
        Timestamp to = ts(today.plusDays(1).atStartOfDay(zone).toInstant());

        Map<String, Long> byCode = new LinkedHashMap<>();
        jdbc.query("SELECT coalesce(error_code, ?) AS code, count(*) AS n FROM fuel_api.ai_request "
                + "WHERE status = 'error' AND coalesce(error_code, '') <> 'ACTION_DISABLED' AND created_at >= ? AND created_at < ? GROUP BY 1 ORDER BY n DESC, code",
                rs -> {
                    byCode.put(rs.getString("code"), rs.getLong("n"));
                }, UNKNOWN, from, to);
        long errors = byCode.values().stream().mapToLong(Long::longValue).sum();
        long requests = n(jdbc.queryForObject(
                "SELECT count(*) FROM fuel_api.ai_request WHERE created_at >= ? AND created_at < ?", Long.class, from, to));

        Map<String, Long> feedback = newFeedbackByKind();
        long newFeedback = feedback.values().stream().mapToLong(Long::longValue).sum();
        long barcodes = n(jdbc.queryForObject(
                "SELECT count(*) FROM fuel_api.barcode_miss WHERE resolved_at IS NULL", Long.class));

        return new ErrorsResponse(
                now.toInstant(),
                range.code(),
                new Kpis(errors, requests, lastError(), byCode.getOrDefault(PROVIDER_ERROR, 0L), lastProvider(),
                        newFeedback, feedback, barcodes),
                byDay(first, range.days(), from, to, byCode),
                byCode.entrySet().stream().map(e -> new CodeCount(e.getKey(), e.getValue())).toList(),
                recent(),
                latency(from, to),
                new Inbox(newFeedback, feedback, barcodes, manyRounds(from, to)),
                maintenance(from, to));
    }

    /** Acción pausada o desactivada: no es un fallo, es un aviso (mantenimiento). Se cuenta aparte. */
    private long maintenance(Timestamp from, Timestamp to) {
        return n(jdbc.queryForObject("SELECT count(*) FROM fuel_api.ai_request WHERE status = 'error' AND error_code = 'ACTION_DISABLED' "
                + "AND created_at >= ? AND created_at < ?", Long.class, from, to));
    }

    private LastError lastError() {
        List<LastError> l = jdbc.query(
                "SELECT created_at, coalesce(error_code, ?) AS code FROM fuel_api.ai_request WHERE status = 'error' AND coalesce(error_code, '') <> 'ACTION_DISABLED' "
                        + "ORDER BY created_at DESC LIMIT 1",
                (rs, i) -> new LastError(rs.getTimestamp("created_at").toInstant(), rs.getString("code")), UNKNOWN);
        return l.isEmpty() ? null : l.get(0);
    }

    private Instant lastProvider() {
        List<Instant> l = jdbc.query(
                "SELECT created_at FROM fuel_api.ai_request WHERE status = 'error' AND error_code = ? "
                        + "ORDER BY created_at DESC LIMIT 1",
                (rs, i) -> rs.getTimestamp("created_at").toInstant(), PROVIDER_ERROR);
        return l.isEmpty() ? null : l.get(0);
    }

    private ByDay byDay(LocalDate first, int days, Timestamp from, Timestamp to, Map<String, Long> byCode) {
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            LocalDate d = first.plusDays(i);
            labels.add(d.getDayOfMonth() + "/" + d.getMonthValue());
        }
        Map<String, List<Long>> counts = new LinkedHashMap<>();
        byCode.keySet().forEach(c -> counts.put(c, new ArrayList<>(java.util.Collections.nCopies(days, 0L))));
        jdbc.query("SELECT coalesce(error_code, ?) AS code, (created_at AT TIME ZONE ?)::date AS d, count(*) AS n "
                + "FROM fuel_api.ai_request WHERE status = 'error' AND coalesce(error_code, '') <> 'ACTION_DISABLED' AND created_at >= ? AND created_at < ? GROUP BY 1, 2",
                rs -> {
                    int i = (int) ChronoUnit.DAYS.between(first, rs.getDate("d").toLocalDate());
                    List<Long> row = counts.get(rs.getString("code"));
                    if (row != null && i >= 0 && i < days) {
                        row.set(i, rs.getLong("n"));
                    }
                }, UNKNOWN, zone.getId(), from, to);
        return new ByDay(labels, counts);
    }

    /** Los 6 últimos errores de todo el histórico (no solo del periodo): con su request_id para buscarlo en los logs. */
    private List<RecentError> recent() {
        return jdbc.query(
                "SELECT r.created_at, coalesce(r.action, r.kind) AS action, coalesce(r.error_code, ?) AS code, r.request_id, "
                        + "r.user_id, u.display_name, u.email "
                        + "FROM fuel_api.ai_request r LEFT JOIN fuel_api.app_user u ON u.id = r.user_id WHERE r.status = 'error' AND coalesce(r.error_code, '') <> 'ACTION_DISABLED' ORDER BY r.created_at DESC LIMIT 6",
                (rs, i) -> new RecentError(rs.getTimestamp("created_at").toInstant(), rs.getString("action"),
                        rs.getString("code"), rs.getString("request_id"), rs.getString("user_id"), who(rs)),
                UNKNOWN);
    }

    private List<ActionLatency> latency(Timestamp from, Timestamp to) {
        return jdbc.query(
                "SELECT action_key, avg(latency_ms) AS avg FROM fuel_llm.llm_call WHERE status IN ('ok','escalated') "
                        + "AND latency_ms IS NOT NULL AND created_at >= ? AND created_at < ? "
                        + "GROUP BY action_key ORDER BY avg DESC",
                (rs, i) -> new ActionLatency(rs.getString("action_key"), Math.round(rs.getDouble("avg"))), from, to);
    }

    private Map<String, Long> newFeedbackByKind() {
        Map<String, Long> m = new LinkedHashMap<>();
        jdbc.query("SELECT kind, count(*) AS n FROM fuel_api.feedback WHERE status = 'nuevo' GROUP BY kind ORDER BY kind",
                rs -> {
                    m.put(rs.getString("kind"), rs.getLong("n"));
                });
        return m;
    }

    private long manyRounds(Timestamp from, Timestamp to) {
        return n(jdbc.queryForObject(
                "SELECT count(*) FROM fuel_api.meal_analysis WHERE rounds >= 3 AND created_at >= ? AND created_at < ?",
                Long.class, from, to));
    }

    /** Análisis con 3 rondas o más en el periodo, los más recientes primero (máx. 50). */
    public java.util.List<ErrorsDtos.RoundsItem> rounds(Range range) {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        LocalDate today = now.toLocalDate();
        Timestamp from = ts(today.minusDays(range.days() - 1L).atStartOfDay(zone).toInstant());
        Timestamp to = ts(today.plusDays(1).atStartOfDay(zone).toInstant());
        return jdbc.query("SELECT a.id, a.created_at, a.user_id, a.mode, a.rounds, u.display_name, u.email, "
                + "EXISTS (SELECT 1 FROM fuel_api.meal m WHERE m.analysis_id = a.id AND m.deleted_at IS NULL) AS saved "
                + "FROM fuel_api.meal_analysis a LEFT JOIN fuel_api.app_user u ON u.id = a.user_id "
                + "WHERE a.rounds >= 3 AND a.created_at >= ? AND a.created_at < ? ORDER BY a.created_at DESC LIMIT 50",
                (rs, i) -> new ErrorsDtos.RoundsItem(rs.getString("id"), rs.getTimestamp("created_at").toInstant(), rs.getString("user_id"),
                        who(rs), rs.getString("mode"), rs.getInt("rounds"), rs.getBoolean("saved")), from, to);
    }

    /** Códigos de barras sin resolver, los más pedidos primero (máx. 50). */
    public java.util.List<ErrorsDtos.BarcodeItem> barcodes() {
        return jdbc.query("SELECT barcode, reason, times, off_name, off_brand, first_seen, last_seen FROM fuel_api.barcode_miss "
                + "WHERE resolved_at IS NULL ORDER BY times DESC, last_seen DESC LIMIT 50",
                (rs, i) -> new ErrorsDtos.BarcodeItem(rs.getString("barcode"), rs.getString("reason"), rs.getInt("times"),
                        rs.getString("off_name"), rs.getString("off_brand"), rs.getTimestamp("first_seen").toInstant(),
                        rs.getTimestamp("last_seen").toInstant()));
    }

    /** Nombre si lo puso, si no el correo enmascarado; null si la cuenta ya no existe. */
    private static String who(java.sql.ResultSet rs) throws java.sql.SQLException {
        String name = rs.getString("display_name");
        if (name != null && !name.isBlank()) {
            return name;
        }
        String email = rs.getString("email");
        return email == null ? null : com.fuel.admin.users.UsersService.mask(email);
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    private static long n(Long v) {
        return v == null ? 0 : v;
    }
}
