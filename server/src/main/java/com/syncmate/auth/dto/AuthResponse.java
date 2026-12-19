package com.syncmate.auth.dto;

public record AuthResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        Long userId,
        String username
) {
    public AuthResponse(String accessToken, String refreshToken, long expiresIn, Long userId, String username) {
        this(accessToken, refreshToken, "Bearer", expiresIn, userId, username);
    }
}
