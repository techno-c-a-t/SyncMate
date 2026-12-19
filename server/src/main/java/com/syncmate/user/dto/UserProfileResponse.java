package com.syncmate.user.dto;

import com.syncmate.user.User;

import java.time.Instant;

public record UserProfileResponse(
        Long id,
        String username,
        String displayName,
        String bio,
        String avatarColor,
        String favoriteActivity,
        Double weightKg,
        Instant createdAt,
        String email,
        String authProvider
) {
    public static UserProfileResponse fromEntity(User user) {
        return new UserProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getBio(),
                user.getAvatarColor() != null ? user.getAvatarColor() : "#22C55E",
                user.getFavoriteActivity() != null ? user.getFavoriteActivity() : "Бег",
                user.getWeightKg(),
                user.getCreatedAt(),
                user.getEmail(),
                user.getAuthProvider().name()
        );
    }
}
