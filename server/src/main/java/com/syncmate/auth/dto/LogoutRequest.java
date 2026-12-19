package com.syncmate.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record LogoutRequest(
        @NotBlank(message = "Refresh-токен обязателен")
        String refreshToken
) {}
