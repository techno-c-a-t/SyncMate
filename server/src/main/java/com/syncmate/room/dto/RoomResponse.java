package com.syncmate.room.dto;

import com.syncmate.room.Room;
import com.syncmate.room.RoomStatus;
import com.syncmate.user.User;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

public record RoomResponse(
    Long id,
    String title,
    String inviteCode,
    RoomStatus status,
    String goal,
    String roomMode,
    String activityType,
    String goalType,
    Double goalValue,
    Double goalLat,
    Double goalLon,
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
    public static RoomResponse fromEntity(Room room) {
        List<User> sortedParticipants = room.getParticipants().stream()
                .sorted(Comparator.comparing(User::getId))
                .toList();
        List<User> sortedBanned = room.getBannedUsers().stream()
                .sorted(Comparator.comparing(User::getId))
                .toList();
        List<User> sortedRecentlyLeft = room.getRecentlyLeftUsers().stream()
                .sorted(Comparator.comparing(User::getId))
                .toList();

        return new RoomResponse(
            room.getId(),
            room.getTitle(),
            room.getInviteCode(),
            room.getStatus(),
            room.getGoal(),
            room.getRoomMode().name(),
            room.getActivityType().name(),
            room.getGoalType().name(),
            room.getGoalValue(),
            room.getGoalLat(),
            room.getGoalLon(),
            room.isPublic(),
            room.isEntryClosed(),
            room.getBroadcastIntervalSec(),
            room.getStartedAt(),
            room.getFinishedAt(),
            room.getOwner().getId(),
            room.getOwner().getUsername(),
            sortedParticipants.stream().map(User::getUsername).toList(),
            sortedParticipants.stream().map(RoomMemberDto::fromEntity).toList(),
            sortedBanned.stream().map(RoomMemberDto::fromEntity).toList(),
            sortedRecentlyLeft.stream().map(RoomMemberDto::fromEntity).toList()
        );
    }
}
