package com.syncmate.auth.google.dto;

import jakarta.validation.constraints.NotBlank;

public record GoogleCodeLoginRequest(
        @NotBlank(message = "Authorization code обязателен")
        String code,
        @NotBlank(message = "redirectUri обязателен")
        String redirectUri,
        @NotBlank(message = "state обязателен")
        String state
) {}
