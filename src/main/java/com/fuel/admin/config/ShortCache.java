package com.fuel.admin.config;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Caché de pocos segundos para las pestañas: cada una hace decenas de consultas a Neon y el panel se refresca solo cada
 * 30-60 s, así que dos personas o dos cambios de pestaña seguidos reutilizan el mismo resultado. 0 la desactiva (tests).
 */
@Component
public class ShortCache {

    private record Entry(long at, Object value) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final long ttlMs;

    public ShortCache(@Value("${fuel.admin.cache-seconds:15}") long seconds) {
        this.ttlMs = seconds * 1000;
    }

    /** Tras un cambio hecho desde el panel, para que se vea al momento y no a los 15 s. */
    public void clear() {
        entries.clear();
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String key, Supplier<T> load) {
        if (ttlMs <= 0) {
            return load.get();
        }
        long now = System.currentTimeMillis();
        Entry e = entries.get(key);
        if (e != null && now - e.at() < ttlMs) {
            return (T) e.value();
        }
        T v = load.get();
        entries.put(key, new Entry(now, v));
        return v;
    }
}
