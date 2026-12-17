package com.fuel.admin.health;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.fuel.admin.config.AdminProperties;

/** Comprueba fuel-api, fuel-llm y la base de datos. Nunca lanza: un fallo es un estado «down». */
@Component
public class ServicePinger {

    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final JdbcTemplate jdbc;
    private final AdminProperties props;

    public ServicePinger(JdbcTemplate jdbc, AdminProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    public List<ServiceStatus> pingAll() {
        CompletableFuture<ServiceStatus> api = CompletableFuture.supplyAsync(() -> ping("fuel-api", props.apiHealthUrl()));
        CompletableFuture<ServiceStatus> llm = CompletableFuture.supplyAsync(() -> ping("fuel-llm", props.llmHealthUrl()));
        ServiceStatus db = database();
        return List.of(api.join(), llm.join(), db);
    }

    public ServiceStatus ping(String name, String url) {
        if (url == null || url.isBlank()) {
            return new ServiceStatus(name, "unconfigured", null, null);
        }
        long t0 = System.nanoTime();
        try {
            HttpResponse<Void> res = http.send(
                    HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            long ms = (System.nanoTime() - t0) / 1_000_000;
            boolean ok = res.statusCode() / 100 == 2;
            return new ServiceStatus(name, ok ? "ok" : "down", ms, ok ? null : "HTTP " + res.statusCode());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ServiceStatus(name, "down", null, "interrumpido");
        } catch (Exception e) {
            return new ServiceStatus(name, "down", null, "sin respuesta");
        }
    }

    ServiceStatus database() {
        long t0 = System.nanoTime();
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return new ServiceStatus("Neon (BD)", "ok", (System.nanoTime() - t0) / 1_000_000, null);
        } catch (Exception e) {
            return new ServiceStatus("Neon (BD)", "down", null, "sin respuesta");
        }
    }
}
