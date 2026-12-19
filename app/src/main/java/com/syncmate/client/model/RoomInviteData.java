package com.syncmate.client.model;

import java.time.Instant;

public record RoomInviteData(
        Long id,
        Long roomId,
        String roomTitle,
        String inviteCode,
        boolean isPublic,
        Long senderId,
        String senderUsername,
        String senderDisplayName,
        String status,
        Instant createdAt
) {
    public String effectiveSenderName() {
        return (senderDisplayName != null && !senderDisplayName.isBlank()) ? senderDisplayName : senderUsername;
    }
}
