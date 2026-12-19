package com.syncmate.client.model;

public record UserSession(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        Long userId,
        String username
) {
}
