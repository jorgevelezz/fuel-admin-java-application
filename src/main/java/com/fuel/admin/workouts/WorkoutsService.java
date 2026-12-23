package com.fuel.admin.workouts;

import java.sql.Date;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.now.Range;
import com.fuel.admin.users.UsersService;
import com.fuel.admin.workouts.WorkoutsDtos.Intensity;
import com.fuel.admin.workouts.WorkoutsDtos.Kpis;
import com.fuel.admin.workouts.WorkoutsDtos.Origin;
import com.fuel.admin.workouts.WorkoutsDtos.PersonRow;
import com.fuel.admin.workouts.WorkoutsDtos.RecentWorkout;
import com.fuel.admin.workouts.WorkoutsDtos.Routines;
import com.fuel.admin.workouts.WorkoutsDtos.SimpleWeek;
import com.fuel.admin.workouts.WorkoutsDtos.Types;
import com.fuel.admin.workouts.WorkoutsDtos.UserWorkouts;
import com.fuel.admin.workouts.WorkoutsDtos.Week;
import com.fuel.admin.workouts.WorkoutsDtos.WorkoutsResponse;

/**
 * Pestaña Entrenos: cuánta gente se mueve con Fuel. Lee SOLO tipo, fecha, duración, intensidad, kcal y origen de
 * {@code fuel_api.workout}; las columnas exercises, lifts y note no se consultan jamás. Correo enmascarado.
 */
@Service
public class WorkoutsService {

    static final int WEEKS = 8;
    private static final int MAX_PEOPLE = 50;
    private static final int RECENT = 10;
    /** Hasta cuántas semanas atrás se mira para contar la racha. */
    private static final int STREAK_LOOKBACK_WEEKS = 104;
    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("d/M");
    private static final String LIVE = "u.status = 'active' AND u.deleted_at IS NULL";

    private record W(UUID userId, LocalDate date, String type, String intensity, Integer duration, Integer kcal, String kcalSource,
                     String source) {
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public WorkoutsService(JdbcTemplate jdbc, Clock clock, AdminProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone());
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    private static LocalDate monday(LocalDate d) {
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static String bucket(String type) {
        return "fuerza".equals(type) ? "fuerza" : "muay".equals(type) ? "muay" : "otros";
    }

    private static boolean kcalReal(W w) {
        return w.kcal() != null && w.kcalSource() != null && !"estimate".equals(w.kcalSource());
    }

    private List<W> load(String extraWhere, LocalDate from, Object... args) {
        List<Object> all = new ArrayList<>(List.of(Date.valueOf(from)));
        all.addAll(List.of(args));
        return jdbc.query("SELECT w.user_id, w.date, w.type, w.intensity, w.duration_min, w.kcal, w.kcal_source, w.source "
                + "FROM fuel_api.workout w JOIN fuel_api.app_user u ON u.id = w.user_id "
                + "WHERE w.deleted_at IS NULL AND " + LIVE + " AND w.date >= ? " + extraWhere + " ORDER BY w.date DESC, w.created_at DESC",
                (rs, i) -> new W(rs.getObject("user_id", UUID.class), rs.getDate("date").toLocalDate(), rs.getString("type"),
                        rs.getString("intensity"), (Integer) rs.getObject("duration_min"), (Integer) rs.getObject("kcal"),
                        rs.getString("kcal_source"), rs.getString("source")),
                all.toArray());
    }

    /** Semanas seguidas con algún entreno hasta la actual; si esta aún no tiene, cuenta desde la anterior (sin castigar). */
    public static int streak(Set<LocalDate> weekStarts, LocalDate today) {
        LocalDate w = monday(today);
        if (!weekStarts.contains(w)) {
            w = w.minusWeeks(1);
        }
        int n = 0;
        while (weekStarts.contains(w)) {
            n++;
            w = w.minusWeeks(1);
        }
        return n;
    }

    private static Integer avg(List<Integer> values) {
        return values.isEmpty() ? null : (int) Math.round(values.stream().mapToInt(Integer::intValue).average().orElse(0));
    }

    private static String top(Map<String, Integer> counts) {
        return counts.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).orElse(null);
    }

    private Types types(List<W> ws) {
        int f = 0, m = 0, o = 0;
        for (W w : ws) {
            switch (bucket(w.type())) {
                case "fuerza" -> f++;
                case "muay" -> m++;
                default -> o++;
            }
        }
        return new Types(f, m, o);
    }

    public WorkoutsResponse workouts(Range range) {
        LocalDate today = today();
        LocalDate thisMonday = monday(today);
        LocalDate firstWeek = thisMonday.minusWeeks(WEEKS - 1);
        LocalDate from = today.minusDays(STREAK_LOOKBACK_WEEKS * 7L);
        List<W> all = load("", from);

        LocalDate d7 = today.minusDays(6), prev7 = today.minusDays(13), d30 = today.minusDays(29), rangeFrom = today.minusDays(range.days() - 1L);
        int w7 = 0, prev = 0;
        Set<UUID> trainers = new HashSet<>();
        List<W> inRange = new ArrayList<>();
        for (W w : all) {
            if (!w.date().isBefore(d7)) {
                w7++;
                trainers.add(w.userId());
            } else if (!w.date().isBefore(prev7)) {
                prev++;
            }
            if (!w.date().isBefore(rangeFrom)) {
                inRange.add(w);
            }
        }
        int accounts = jdbc.queryForObject("SELECT count(*) FROM fuel_api.app_user u WHERE " + LIVE, Integer.class);

        int[][] weekCounts = new int[WEEKS][3];
        for (W w : all) {
            int idx = (int) java.time.temporal.ChronoUnit.WEEKS.between(firstWeek, monday(w.date()));
            if (idx >= 0 && idx < WEEKS) {
                weekCounts[idx][0]++;
                String b = bucket(w.type());
                if ("fuerza".equals(b)) {
                    weekCounts[idx][1]++;
                } else if ("muay".equals(b)) {
                    weekCounts[idx][2]++;
                }
            }
        }
        List<Week> weeks = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            int[] c = weekCounts[i];
            LocalDate start = firstWeek.plusWeeks(i);
            weeks.add(new Week(start, LABEL.format(start), c[0], c[1], c[2], c[0] - c[1] - c[2]));
        }

        int alta = 0, media = 0, suave = 0, sin = 0, real = 0;
        Map<String, Integer> sources = new LinkedHashMap<>();
        List<Integer> durations = new ArrayList<>();
        for (W w : inRange) {
            String in = w.intensity();
            if ("alta".equals(in)) {
                alta++;
            } else if ("media".equals(in)) {
                media++;
            } else if ("suave".equals(in)) {
                suave++;
            } else {
                sin++;
            }
            sources.merge(w.source() == null ? "desconocido" : w.source(), 1, Integer::sum);
            if (kcalReal(w)) {
                real++;
            }
            if (w.duration() != null) {
                durations.add(w.duration());
            }
        }

        String highlight = w7 > prev ? "+" + (w7 - prev) + " que la semana pasada 💪"
                : w7 == prev ? "Mismo ritmo que la semana pasada, ¡a seguir!" : "Semana más tranquila: cada entreno suma 🙌";
        Kpis kpis = new Kpis(w7, prev, trainers.size(), accounts, avg(durations), highlight);

        Map<UUID, List<W>> byUser = new HashMap<>();
        for (W w : all) {
            byUser.computeIfAbsent(w.userId(), k -> new ArrayList<>()).add(w);
        }
        List<PersonRow> people = jdbc.query("SELECT u.id, u.display_name, u.email FROM fuel_api.app_user u WHERE " + LIVE,
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    List<W> mine = byUser.getOrDefault(id, List.of());
                    int c7 = 0, c30 = 0;
                    Set<LocalDate> weekSet = new HashSet<>();
                    LocalDate last = null;
                    for (W w : mine) {
                        if (!w.date().isBefore(d7)) {
                            c7++;
                        }
                        if (!w.date().isBefore(d30)) {
                            c30++;
                        }
                        weekSet.add(monday(w.date()));
                        if (last == null || w.date().isAfter(last)) {
                            last = w.date();
                        }
                    }
                    int streak = streak(weekSet, today);
                    String status = mine.isEmpty() ? "sin_entrenos" : streak >= 2 ? "constante" : "retomando";
                    return new PersonRow(id.toString(), rs.getString("display_name"), UsersService.mask(rs.getString("email")), c7, c30,
                            streak, last, status);
                });
        people.sort(Comparator.comparingInt(PersonRow::workouts7d).reversed().thenComparing(Comparator.comparingInt(PersonRow::workouts30d).reversed())
                .thenComparing(PersonRow::userId));
        if (people.size() > MAX_PEOPLE) {
            people = new ArrayList<>(people.subList(0, MAX_PEOPLE));
        }
        return new WorkoutsResponse(Instant.now(clock), range.code(), kpis, weeks, types(inRange), new Intensity(alta, media, suave, sin),
                new Origin(sources, real, inRange.size()), new Routines(false), people);
    }

    public UserWorkouts user(UUID id) {
        List<String[]> who = jdbc.query("SELECT u.display_name, u.email FROM fuel_api.app_user u WHERE u.id = ? AND " + LIVE,
                (rs, i) -> new String[] { rs.getString(1), rs.getString(2) }, id);
        if (who.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No encuentro a esta persona");
        }
        LocalDate today = today();
        LocalDate thisMonday = monday(today);
        LocalDate firstWeek = thisMonday.minusWeeks(WEEKS - 1);
        LocalDate d7 = today.minusDays(6), d30 = today.minusDays(29);
        List<W> all = load("AND w.user_id = ?", today.minusDays(STREAK_LOOKBACK_WEEKS * 7L), id);

        int[] weekTotals = new int[WEEKS];
        Set<LocalDate> weekSet = new HashSet<>();
        int c7 = 0, c30 = 0, thisWeek = 0;
        List<Integer> durations = new ArrayList<>();
        Map<String, Integer> intensities = new HashMap<>(), sources = new HashMap<>();
        for (W w : all) {
            LocalDate m = monday(w.date());
            weekSet.add(m);
            if (m.equals(thisMonday)) {
                thisWeek++;
            }
            int idx = (int) java.time.temporal.ChronoUnit.WEEKS.between(firstWeek, m);
            if (idx >= 0 && idx < WEEKS) {
                weekTotals[idx]++;
            }
            if (!w.date().isBefore(d7)) {
                c7++;
            }
            if (!w.date().isBefore(d30)) {
                c30++;
                if (w.duration() != null) {
                    durations.add(w.duration());
                }
                if (w.intensity() != null) {
                    intensities.merge(w.intensity(), 1, Integer::sum);
                }
                if (w.source() != null) {
                    sources.merge(w.source(), 1, Integer::sum);
                }
            }
        }
        List<SimpleWeek> weeks = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            LocalDate start = firstWeek.plusWeeks(i);
            weeks.add(new SimpleWeek(start, LABEL.format(start), weekTotals[i]));
        }
        List<RecentWorkout> recent = all.stream().limit(RECENT)
                .map(w -> new RecentWorkout(w.date(), w.type(), w.duration(), w.intensity(), w.kcal(), kcalReal(w), w.source())).toList();
        long total = jdbc.queryForObject("SELECT count(*) FROM fuel_api.workout WHERE user_id = ? AND deleted_at IS NULL", Long.class, id);
        String highlight = thisWeek >= 3 ? thisWeek + " esta semana · ¡buen ritmo! 💪"
                : thisWeek > 0 ? thisWeek + " esta semana · ¡cada entreno suma! 🙌"
                : "Aún sin entrenos esta semana · un buen momento para retomar 🙌";
        return new UserWorkouts(id.toString(), who.get(0)[0], UsersService.mask(who.get(0)[1]), (int) total, c7, thisWeek, c30,
                streak(weekSet, today), avg(durations), types(all.stream().filter(w -> !w.date().isBefore(d30)).toList()),
                top(intensities), top(sources), highlight, weeks, recent);
    }
}
