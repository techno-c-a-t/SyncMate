package com.syncmate.user.dto;

import com.syncmate.user.User;

public record UserSummaryResponse(
        Long id,
        String username,
        String displayName,
        String avatarColor
) {
    public static UserSummaryResponse fromEntity(User user) {
        return new UserSummaryResponse(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getAvatarColor() != null ? user.getAvatarColor() : "#22C55E"
        );
    }
}
