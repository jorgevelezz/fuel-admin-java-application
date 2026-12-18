package com.fuel.admin;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fuel.admin.invites.FuelApiClient;

@IntegrationTest
class FoodsTest {

    private static final UUID U1 = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID MINE = UUID.fromString("11111111-0000-0000-0000-000000000001");
    private static final UUID RICE = UUID.fromString("22222222-0000-0000-0000-000000000002");
    private static final UUID EGG = UUID.fromString("33333333-0000-0000-0000-000000000003");
    private static final UUID OFF = UUID.fromString("44444444-0000-0000-0000-000000000004");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean FuelApiClient api;

    private void seed() {
        jdbc.update("INSERT INTO fuel_api.food (id, source, name_original, name_es, kcal, fiber_g, salt_g, sugar_g, barcode, owner_user_id) VALUES "
                + "(?, 'ciqual', 'Riz', 'Arroz', 130, 0.4, 0.01, null, null, null), "
                + "(?, 'usda-sr', 'Egg', null, 143, null, null, null, null, null), "
                + "(?, 'off', 'Galletas', 'Galletas', 450, 2, 1, 20, '8412345678901', null), "
                + "(?, 'user', 'Mi tarta secreta', 'Mi tarta secreta', 300, null, null, null, null, ?)", RICE, EGG, OFF, MINE, U1);
        jdbc.update("INSERT INTO fuel_api.food_catalog_file VALUES ('ciqual.csv.gz', '8cbee42abcdef', 3341, '2026-12-15T14:41:00Z')");
        UUID m1 = UUID.randomUUID(), m2 = UUID.randomUUID();
        jdbc.update("INSERT INTO fuel_api.meal (id, user_id, date) VALUES (?, ?, '2026-12-16'), (?, ?, '2026-12-17')", m1, U1, m2, U1);
        jdbc.update("INSERT INTO fuel_api.meal_item (meal_id, food_id) VALUES (?, ?), (?, null), (?, null)", m1, RICE, m1, m2);
        jdbc.update("INSERT INTO fuel_api.user_food_use (user_id, food_id, times) VALUES (?, ?, 5), (?, ?, 2), (?, ?, 9)", U1, RICE, U1, EGG, U1, MINE);
        jdbc.update("INSERT INTO fuel_api.barcode_miss (barcode, resolved_at, times) VALUES ('1', null, 3), ('2', null, 1), ('3', now(), 4)");
    }

    @Test
    void exigeToken() throws Exception {
        mvc.perform(get("/api/v1/foods")).andExpect(status().isUnauthorized());
    }

    @Test
    void baseVaciaDevuelveCeros() throws Exception {
        mvc.perform(get("/api/v1/foods").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.foods").value(0))
                .andExpect(jsonPath("$.top.length()").value(0))
                .andExpect(jsonPath("$.files.length()").value(0));
    }

    @Test
    void catalogoTraduccionUsoYCodigosDeBarras() throws Exception {
        seed();
        mvc.perform(get("/api/v1/foods").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.foods").value(3))              // el alimento propio no es del catálogo
                .andExpect(jsonPath("$.kpis.translated").value(2))
                .andExpect(jsonPath("$.kpis.withKcal").value(3))
                .andExpect(jsonPath("$.kpis.mealsTotal").value(2))
                .andExpect(jsonPath("$.kpis.mealsWithFood").value(1))
                .andExpect(jsonPath("$.bySource[0].foods").value(1))
                .andExpect(jsonPath("$.files[0].version").value("8cbee42"))
                .andExpect(jsonPath("$.files[0].rows").value(3341))
                .andExpect(jsonPath("$.usage.itemsTotal").value(3))
                .andExpect(jsonPath("$.usage.itemsLinked").value(1))
                .andExpect(jsonPath("$.usage.foodsUsed").value(3))
                .andExpect(jsonPath("$.usage.totalUses").value(16))
                .andExpect(jsonPath("$.usage.userFoods").value(1))
                .andExpect(jsonPath("$.barcodes.savedFromOff").value(1))
                .andExpect(jsonPath("$.barcodes.unresolved").value(2))
                .andExpect(jsonPath("$.barcodes.unresolvedSightings").value(4));
    }

    @Test
    void masUsadosSoloDelCatalogoYCoberturaPorFuente() throws Exception {
        seed();
        mvc.perform(get("/api/v1/foods").with(jwt()))
                .andExpect(jsonPath("$.top.length()").value(2))
                .andExpect(jsonPath("$.top[0].name").value("Arroz"))
                .andExpect(jsonPath("$.top[0].times").value(5))
                .andExpect(jsonPath("$.top[1].name").value("Egg"))        // sin traducir: nombre original
                .andExpect(jsonPath("$.coverage.length()").value(3))
                .andExpect(content().string(Matchers.not(Matchers.containsString("secreta"))));
        mvc.perform(get("/api/v1/foods").with(jwt()))
                .andExpect(jsonPath("$.coverage[?(@.source=='ciqual')].withFiber").value(1))
                .andExpect(jsonPath("$.coverage[?(@.source=='ciqual')].withSugar").value(0))
                .andExpect(jsonPath("$.coverage[?(@.source=='off')].withSugar").value(1));
    }

    @Test
    void ingredientsNotFoundGoThroughFuelApiAndCarryReasons() throws Exception {
        org.mockito.Mockito.when(api.configured()).thenReturn(true);
        org.mockito.Mockito.when(api.notFoundFoods(0, 50)).thenReturn(java.util.Map.of("items",
                java.util.List.of(java.util.Map.of("name", "salsa secreta", "times", 3)), "page", 0, "size", 50, "total", 1));
        mvc.perform(get("/api/v1/foods/not-found")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/foods/not-found").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value("salsa secreta")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/foods/not-found?size=999&page=-3").with(jwt())).andExpect(status().isOk());
        org.mockito.Mockito.verify(api).notFoundFoods(0, 200);
        org.mockito.Mockito.when(api.configured()).thenReturn(false);
        mvc.perform(get("/api/v1/foods/not-found").with(jwt())).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("El panel aún no está conectado a fuel-api"));
    }
}
