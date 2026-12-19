package com.syncmate.client.model;

public record PingStatus(
        boolean reachable,
        boolean authenticated,
        long latencyMs,
        String message
) {
}
