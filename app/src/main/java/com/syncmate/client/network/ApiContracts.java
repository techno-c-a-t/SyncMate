package com.syncmate.client.network;

import com.syncmate.client.model.RoomStatus;

import java.time.Instant;
import java.util.List;

public final class ApiContracts {

    private ApiContracts() {
    }

    public record RegisterRequest(String username, String password) {}
    public record LoginRequest(String username, String password) {}
    public record RefreshRequest(String refreshToken) {}
    public record LogoutRequest(String refreshToken) {}

    public record AuthResponse(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresIn,
            Long userId,
            String username
    ) {}

    public record PingResponse(String status, String message, Instant timestamp) {}

    public record AuthPingResponse(
            String status,
            String message,
            Long userId,
            String username,
            Instant timestamp
    ) {}

    public record CreateRoomRequest(
            String title,
            Long ownerId,
            String goal,
            Boolean isPublic,
            Integer broadcastIntervalSec,
            String roomMode,
            String goalType,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        public CreateRoomRequest(
                String title,
                Long ownerId,
                String goal,
                Boolean isPublic,
                Integer broadcastIntervalSec
        ) {
            this(title, ownerId, goal, isPublic, broadcastIntervalSec, "NORMAL", "NONE", null, null, null);
        }
    }

    public record UpdateGoalRequest(
            String goal,
            String goalType,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        public UpdateGoalRequest(String goal) {
            this(goal, null, null, null, null);
        }
    }

    public record UpdateEntryRequest(boolean entryClosed) {}
    public record UpdateBroadcastIntervalRequest(int broadcastIntervalSec) {}

    public record RoomMemberDto(
            Long id,
            String username,
            String displayName,
            String avatarColor
    ) {}

    public record RoomResponse(
            Long id,
            String title,
            String inviteCode,
            RoomStatus status,
            String goal,
            boolean isPublic,
            boolean entryClosed,
            int broadcastIntervalSec,
            Instant startedAt,
            Instant finishedAt,
            Long ownerId,
            String ownerUsername,
            List<String> participantUsernames,
            List<RoomMemberDto> participants,
            List<RoomMemberDto> bannedUsers,
            List<RoomMemberDto> recentlyLeftUsers,
            String roomMode,
            String goalType,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        public RoomResponse(
                Long id,
                String title,
                String inviteCode,
                RoomStatus status,
                String goal,
                boolean isPublic,
                boolean entryClosed,
                int broadcastIntervalSec,
                Instant startedAt,
                Instant finishedAt,
                Long ownerId,
                String ownerUsername,
                List<String> participantUsernames,
                List<RoomMemberDto> participants,
                List<RoomMemberDto> bannedUsers,
                List<RoomMemberDto> recentlyLeftUsers
        ) {
            this(id, title, inviteCode, status, goal, isPublic, entryClosed, broadcastIntervalSec,
                    startedAt, finishedAt, ownerId, ownerUsername, participantUsernames, participants,
                    bannedUsers, recentlyLeftUsers, "NORMAL", "NONE", null, null, null);
        }
    }

    public record PublicRoomsPageResponse(
            List<String> inviteCodes,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean hasNext
    ) {}

    public record UserProfileResponse(
            Long id,
            String username,
            String displayName,
            String bio,
            String avatarColor,
            String favoriteActivity,
            Double weightKg,
            Instant createdAt
    ) {
        public UserProfileResponse(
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
    }

    public record UpdateProfileRequest(
            String displayName,
            String bio,
            String avatarColor,
            String favoriteActivity,
            Double weightKg
    ) {
        public UpdateProfileRequest(
                String displayName,
                String bio,
                String avatarColor,
                String favoriteActivity
        ) {
            this(displayName, bio, avatarColor, favoriteActivity, null);
        }
    }

    public record UserSummaryResponse(
            Long id,
            String username,
            String displayName,
            String avatarColor
    ) {}

    public record FriendDto(
            Long userId,
            String username,
            String displayName,
            String avatarColor,
            Instant friendsSince
    ) {}

    public record FriendRequestDto(
            Long requestId,
            Long userId,
            String username,
            String displayName,
            String avatarColor,
            String status,
            Instant createdAt
    ) {}

    public record FriendRequestsResponse(
            List<FriendRequestDto> incoming,
            List<FriendRequestDto> outgoing
    ) {}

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
    ) {}

    public record SendMessageRequest(String content) {}

    public record ChatMessageResponse(
            Long id,
            Long roomId,
            Long senderId,
            String senderUsername,
            String senderDisplayName,
            String senderAvatarColor,
            String content,
            Instant createdAt
    ) {}

    public record ErrorResponse(String errorCode, String message, Instant timestamp) {}
}
