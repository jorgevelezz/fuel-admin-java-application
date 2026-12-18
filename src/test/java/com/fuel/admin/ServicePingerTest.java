package com.fuel.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.net.InetSocketAddress;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.fuel.admin.config.AdminProperties;
import com.fuel.admin.health.ServicePinger;
import com.fuel.admin.health.ServiceStatus;
import com.sun.net.httpserver.HttpServer;

class ServicePingerTest {

    private HttpServer server;
    private ServicePinger pinger;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", ex -> { ex.sendResponseHeaders(200, -1); ex.close(); });
        server.createContext("/ko", ex -> { ex.sendResponseHeaders(503, -1); ex.close(); });
        server.start();
        pinger = new ServicePinger(mock(JdbcTemplate.class), new AdminProperties("x".repeat(32), 8, null, null, null, null, null, null, null, null, null, null));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    @Test
    void respuesta2xxEsOkConLatencia() {
        ServiceStatus s = pinger.ping("api", url("/ok"));
        assertThat(s.state()).isEqualTo("ok");
        assertThat(s.latencyMs()).isNotNull();
    }

    @Test
    void respuestaDeErrorOSinServidorEsDownSinLanzar() {
        assertThat(pinger.ping("api", url("/ko")).state()).isEqualTo("down");
        assertThat(pinger.ping("api", "http://127.0.0.1:1/x").state()).isEqualTo("down");
    }

    @Test
    void sinUrlEsSinConfigurar() {
        assertThat(pinger.ping("api", "").state()).isEqualTo("unconfigured");
        assertThat(pinger.ping("api", null).state()).isEqualTo("unconfigured");
    }
}
