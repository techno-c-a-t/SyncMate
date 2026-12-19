package com.syncmate.auth.google.dto;

public record GoogleConfigResponse(
        boolean enabled,
        String clientId,
        boolean hasWebCodeFlow,
        boolean hasDesktopCodeFlow
) {}
