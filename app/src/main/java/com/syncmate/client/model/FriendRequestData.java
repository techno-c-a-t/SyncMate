package com.syncmate.client.model;

import java.time.Instant;

public record FriendRequestData(
        Long requestId,
        Long userId,
        String username,
        String displayName,
        String avatarColor,
        String status,
        Instant createdAt
) {
    public String effectiveName() {
        return (displayName != null && !displayName.isBlank()) ? displayName : username;
    }
}
