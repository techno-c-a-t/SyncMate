package com.syncmate.room.dto;

import com.syncmate.room.RoomInvite;

import java.time.Instant;

public record RoomInviteResponse(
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
    public static RoomInviteResponse fromEntity(RoomInvite invite) {
        return new RoomInviteResponse(
                invite.getId(),
                invite.getRoom().getId(),
                invite.getRoom().getTitle(),
                invite.getRoom().getInviteCode(),
                invite.getRoom().isPublic(),
                invite.getSender().getId(),
                invite.getSender().getUsername(),
                invite.getSender().getDisplayName(),
                invite.getStatus().name(),
                invite.getCreatedAt()
        );
    }
}
