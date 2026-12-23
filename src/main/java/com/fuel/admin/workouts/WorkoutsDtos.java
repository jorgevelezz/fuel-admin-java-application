package com.fuel.admin.workouts;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Contrato JSON de la pestaña Entrenos. Solo recuentos y datos de resumen: nunca ejercicios, pesos ni notas. */
public final class WorkoutsDtos {

    private WorkoutsDtos() {
    }

    /** Entrenos 7 d (y los 7 anteriores), personas que entrenan, duración media (en el periodo elegido). */
    public record Kpis(int workouts7d, int workoutsPrev7d, int trainers7d, int accounts, Integer avgDurationMin, String highlight) {
    }

    /** Una semana (lunes a domingo, Madrid): total y por tipo (fuerza, muay thai, otros). */
    public record Week(LocalDate weekStart, String label, int total, int fuerza, int muay, int otros) {
    }

    public record Types(int fuerza, int muay, int otros) {
    }

    public record Intensity(int alta, int media, int suave, int sinDato) {
    }

    /** bySource: hevy, manual, live… tal cual en la base. kcalReal = entrenos con kcal medidas (reloj) sobre el total. */
    public record Origin(Map<String, Integer> bySource, int kcalReal, int total) {
    }

    /** Las rutinas aún no se sincronizan con el servidor: available=false hasta que exista su tabla. */
    public record Routines(boolean available) {
    }

    /** status: «constante» (racha de 2+ semanas), «retomando» (entrena pero sin racha) o «sin_entrenos». */
    public record PersonRow(String userId, String name, String email, int workouts7d, int workouts30d, int streakWeeks,
                            LocalDate lastWorkout, String status) {
    }

    public record WorkoutsResponse(Instant generatedAt, String range, Kpis kpis, List<Week> weeks, Types types, Intensity intensity,
                                   Origin origin, Routines routines, List<PersonRow> people) {
    }

    public record RecentWorkout(LocalDate date, String type, Integer durationMin, String intensity, Integer kcal, boolean kcalReal,
                                String source) {
    }

    public record SimpleWeek(LocalDate weekStart, String label, int total) {
    }

    public record UserWorkouts(String userId, String name, String email, int total, int workouts7d, int thisWeek, int workouts30d,
                               int streakWeeks, Integer avgDurationMin, Types types, String topIntensity, String topSource,
                               String highlight, List<SimpleWeek> weeks, List<RecentWorkout> recent) {
    }
}
