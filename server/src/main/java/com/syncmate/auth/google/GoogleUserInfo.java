package com.syncmate.auth.google;

public record GoogleUserInfo(
        String sub,
        String email,
        boolean emailVerified,
        String name
) {}
