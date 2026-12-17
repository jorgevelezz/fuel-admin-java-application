package com.fuel.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Reloj fijo: 17-12-2026 15:30 en Madrid (UTC+1), para que «hoy» no dependa de cuándo se lancen los tests. */
@TestConfiguration
public class TestClockConfig {

    public static final Instant NOW = Instant.parse("2026-12-17T14:30:00Z");

    @Bean
    @Primary
    Clock fixedClock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }
}
