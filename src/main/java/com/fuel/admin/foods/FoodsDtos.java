package com.fuel.admin.foods;

import java.time.Instant;
import java.util.List;

public final class FoodsDtos {

    private FoodsDtos() {
    }

    public record Kpis(long foods, long translated, long withKcal, long mealsTotal, long mealsWithFood) {
    }

    public record SourceCount(String source, long foods) {
    }

    public record CatalogFile(String name, int rows, Instant loadedAt, String version) {
    }

    public record Usage(long itemsLinked, long itemsTotal, long foodsUsed, long totalUses, long userFoods) {
    }

    public record TopFood(String name, String source, long times) {
    }

    public record Barcodes(long savedFromOff, long unresolved, long unresolvedSightings) {
    }

    public record Coverage(String source, long foods, long withFiber, long withSalt, long withSugar) {
    }

    public record FoodsResponse(Instant generatedAt, Kpis kpis, List<SourceCount> bySource, List<CatalogFile> files, Usage usage,
                                List<TopFood> top, Barcodes barcodes, List<Coverage> coverage) {
    }
}
