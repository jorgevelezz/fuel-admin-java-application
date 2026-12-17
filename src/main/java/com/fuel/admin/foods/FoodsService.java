package com.fuel.admin.foods;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fuel.admin.foods.FoodsDtos.Barcodes;
import com.fuel.admin.foods.FoodsDtos.CatalogFile;
import com.fuel.admin.foods.FoodsDtos.Coverage;
import com.fuel.admin.foods.FoodsDtos.FoodsResponse;
import com.fuel.admin.foods.FoodsDtos.Kpis;
import com.fuel.admin.foods.FoodsDtos.SourceCount;
import com.fuel.admin.foods.FoodsDtos.TopFood;
import com.fuel.admin.foods.FoodsDtos.Usage;

/**
 * Pestaña Alimentos: qué hay en el catálogo y cuánto se usa. Solo lectura. Los alimentos creados por usuarios se cuentan
 * pero su nombre no se muestra (puede ser personal); los «más usados» son solo del catálogo común.
 */
@Service
public class FoodsService {

    private static final int TOP = 10;
    private static final String CATALOG = "owner_user_id IS NULL";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public FoodsService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }

    public FoodsResponse foods() {
        Kpis kpis = new Kpis(
                count("SELECT count(*) FROM fuel_api.food WHERE " + CATALOG),
                count("SELECT count(*) FROM fuel_api.food WHERE " + CATALOG + " AND name_es IS NOT NULL AND name_es <> ''"),
                count("SELECT count(*) FROM fuel_api.food WHERE " + CATALOG + " AND kcal IS NOT NULL"),
                count("SELECT count(*) FROM fuel_api.meal WHERE deleted_at IS NULL"),
                count("SELECT count(DISTINCT m.id) FROM fuel_api.meal m JOIN fuel_api.meal_item i ON i.meal_id = m.id "
                        + "WHERE m.deleted_at IS NULL AND i.food_id IS NOT NULL"));

        List<SourceCount> bySource = jdbc.query(
                "SELECT source, count(*) FROM fuel_api.food WHERE " + CATALOG + " GROUP BY source ORDER BY count(*) DESC",
                (rs, i) -> new SourceCount(rs.getString(1), rs.getLong(2)));

        List<CatalogFile> files = jdbc.query("SELECT name, rows, loaded_at, left(sha256, 7) FROM fuel_api.food_catalog_file ORDER BY name",
                (rs, i) -> new CatalogFile(rs.getString(1), rs.getInt(2), rs.getTimestamp(3).toInstant(), rs.getString(4)));

        Usage usage = new Usage(
                count("SELECT count(*) FROM fuel_api.meal_item i JOIN fuel_api.meal m ON m.id = i.meal_id WHERE m.deleted_at IS NULL AND i.food_id IS NOT NULL"),
                count("SELECT count(*) FROM fuel_api.meal_item i JOIN fuel_api.meal m ON m.id = i.meal_id WHERE m.deleted_at IS NULL"),
                count("SELECT count(DISTINCT food_id) FROM fuel_api.user_food_use"),
                count("SELECT coalesce(sum(times),0) FROM fuel_api.user_food_use"),
                count("SELECT count(*) FROM fuel_api.food WHERE owner_user_id IS NOT NULL"));

        List<TopFood> top = jdbc.query(
                "SELECT coalesce(nullif(f.name_es,''), f.name_original), f.source, sum(u.times) AS n FROM fuel_api.user_food_use u "
                        + "JOIN fuel_api.food f ON f.id = u.food_id WHERE f." + CATALOG + " GROUP BY f.id, f.name_es, f.name_original, f.source "
                        + "ORDER BY n DESC, 1 LIMIT " + TOP,
                (rs, i) -> new TopFood(rs.getString(1), rs.getString(2), rs.getLong(3)));

        Barcodes barcodes = new Barcodes(
                count("SELECT count(*) FROM fuel_api.food WHERE barcode IS NOT NULL AND " + CATALOG),
                count("SELECT count(*) FROM fuel_api.barcode_miss WHERE resolved_at IS NULL"),
                count("SELECT coalesce(sum(times),0) FROM fuel_api.barcode_miss WHERE resolved_at IS NULL"));

        List<Coverage> coverage = jdbc.query(
                "SELECT source, count(*), count(fiber_g), count(salt_g), count(sugar_g) FROM fuel_api.food WHERE " + CATALOG
                        + " GROUP BY source ORDER BY count(*) DESC",
                (rs, i) -> new Coverage(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)));

        return new FoodsResponse(Instant.now(clock), kpis, bySource, files, usage, top, barcodes, coverage);
    }
}
