package com.fuel.admin.feedback;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.feedback.FeedbackDtos.FeedbackPage;
import com.fuel.admin.feedback.FeedbackDtos.Item;

/**
 * Pestaña Comentarios: lo que las personas escriben a propósito desde «Enviar comentario». Solo lectura. No incluye chats,
 * fotos ni notas, y el correo sale enmascarado.
 */
@Service
public class FeedbackService {

    static final Set<String> KINDS = Set.of("bug", "idea", "otro");
    static final Set<String> STATUSES = Set.of("nuevo", "visto", "hecho", "descartado");

    private final JdbcTemplate jdbc;

    public FeedbackService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public FeedbackPage list(String kind, String status, int page, int size) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (kind != null && KINDS.contains(kind)) {
            where.append(" AND f.kind = ?");
            args.add(kind);
        }
        if (status != null && STATUSES.contains(status)) {
            where.append(" AND f.status = ?");
            args.add(status);
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM fuel_api.feedback f" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<Item> items = jdbc.query(
                "SELECT f.id::text AS id, f.kind, f.message, f.screen, f.app_version, f.device, f.status, f.created_at, u.email "
                        + "FROM fuel_api.feedback f LEFT JOIN fuel_api.app_user u ON u.id = f.user_id" + where
                        + " ORDER BY f.created_at DESC, f.id LIMIT ? OFFSET ?",
                (rs, i) -> new Item(rs.getString("id"), rs.getString("kind"), rs.getString("message"), rs.getString("screen"),
                        rs.getString("app_version"), rs.getString("device"), rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getString("email") == null ? null : com.fuel.admin.users.UsersService.mask(rs.getString("email"))),
                pageArgs.toArray());
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String s : List.of("nuevo", "visto", "hecho", "descartado")) {
            byStatus.put(s, 0L);
        }
        jdbc.query("SELECT status, count(*) AS n FROM fuel_api.feedback GROUP BY status", rs -> {
            byStatus.put(rs.getString("status"), rs.getLong("n"));
        });
        return new FeedbackPage(items, page, size, total == null ? 0 : total, byStatus);
    }
}
