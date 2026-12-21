package com.syncmate.chat.dto;

import com.syncmate.chat.ChatMessage;

import java.time.Instant;

public record ChatMessageResponse(
        Long id,
        Long roomId,
        Long senderId,
        String senderUsername,
        String senderDisplayName,
        String senderAvatarColor,
        String content,
        String clientMessageId,
        Instant createdAt
) {
    public static ChatMessageResponse fromEntity(ChatMessage message) {
        return new ChatMessageResponse(
                message.getId(),
                message.getRoom().getId(),
                message.getSender().getId(),
                message.getSender().getUsername(),
                message.getSender().getDisplayName(),
                message.getSender().getAvatarColor() != null ? message.getSender().getAvatarColor() : "#22C55E",
                message.getContent(),
                message.getClientMessageId(),
                message.getCreatedAt()
        );
    }
}
