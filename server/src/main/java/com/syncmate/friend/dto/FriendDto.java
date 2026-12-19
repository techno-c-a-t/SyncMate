package com.syncmate.friend.dto;

import java.time.Instant;

public record FriendDto(
        Long userId,
        String username,
        String displayName,
        String avatarColor,
        Instant friendsSince
) {}
