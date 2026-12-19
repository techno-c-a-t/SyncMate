package com.syncmate.client.model;

import java.time.Instant;

public record FriendData(
        Long userId,
        String username,
        String displayName,
        String avatarColor,
        Instant friendsSince
) {
    public String effectiveName() {
        return (displayName != null && !displayName.isBlank()) ? displayName : username;
    }
}
