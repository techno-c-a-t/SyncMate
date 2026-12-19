package com.syncmate.room.dto;

import com.syncmate.user.User;

public record RoomMemberDto(
        Long id,
        String username,
        String displayName,
        String avatarColor
) {
    public static RoomMemberDto fromEntity(User user) {
        return new RoomMemberDto(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getAvatarColor() != null ? user.getAvatarColor() : "#22C55E"
        );
    }
}
