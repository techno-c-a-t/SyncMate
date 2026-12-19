package com.syncmate.client.model;

import java.time.Instant;

public record UserProfile(
        Long id,
        String username,
        String displayName,
        String bio,
        String avatarColor,
        String favoriteActivity,
        Double weightKg,
        Instant createdAt
) {
    public UserProfile(
            Long id,
            String username,
            String displayName,
            String bio,
            String avatarColor,
            String favoriteActivity,
            Instant createdAt
    ) {
        this(id, username, displayName, bio, avatarColor, favoriteActivity, 70.0, createdAt);
    }

    public String effectiveName() {
        return (displayName != null && !displayName.isBlank()) ? displayName : username;
    }

    public double effectiveWeightKg() {
        return (weightKg != null && Double.isFinite(weightKg) && weightKg > 0.0) ? weightKg : 70.0;
    }
}
