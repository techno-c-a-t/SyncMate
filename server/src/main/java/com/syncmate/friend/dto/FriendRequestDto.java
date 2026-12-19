package com.syncmate.friend.dto;

import java.time.Instant;

public record FriendRequestDto(
        Long requestId,
        Long userId,
        String username,
        String displayName,
        String avatarColor,
        String status,
        Instant createdAt
) {}
