package com.syncmate.auth.google.dto;

public record GoogleAuthUrlResponse(
        String authUrl,
        String state
) {}
