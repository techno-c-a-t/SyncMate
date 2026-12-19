package com.syncmate.client.model;

import java.time.Instant;

public record ChatMessageData(
        Long id,
        Long roomId,
        Long senderId,
        String senderUsername,
        String senderDisplayName,
        String senderAvatarColor,
        String content,
        Instant createdAt
) {
    public String effectiveSenderName() {
        return (senderDisplayName != null && !senderDisplayName.isBlank()) ? senderDisplayName : senderUsername;
    }
}
