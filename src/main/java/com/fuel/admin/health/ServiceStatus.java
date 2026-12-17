package com.fuel.admin.health;

/** Estado de un servicio: ok, down o unconfigured; latencia en ms si respondió. */
public record ServiceStatus(String name, String state, Long latencyMs, String detail) {
}
