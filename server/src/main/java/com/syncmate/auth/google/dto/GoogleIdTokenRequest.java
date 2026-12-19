package com.syncmate.auth.google.dto;

import jakarta.validation.constraints.NotBlank;

public record GoogleIdTokenRequest(
        @NotBlank(message = "idToken обязателен")
        String idToken
) {}
