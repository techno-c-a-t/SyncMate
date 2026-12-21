package com.syncmate.client.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record RoomData(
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
        List<RoomMember> participants,
        List<RoomMember> bannedUsers,
        List<RoomMember> recentlyLeftUsers,
        String roomMode,
        String activityType,
        String goalType,
        Double goalValue,
        Double goalLat,
        Double goalLon
) {
    public RoomData(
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
            List<RoomMember> participants,
            List<RoomMember> bannedUsers,
            List<RoomMember> recentlyLeftUsers,
            String roomMode,
            String goalType,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        this(id, title, inviteCode, status, goal, isPublic, entryClosed, broadcastIntervalSec,
                startedAt, finishedAt, ownerId, ownerUsername, participantUsernames, participants,
                bannedUsers, recentlyLeftUsers, roomMode, "RUNNING", goalType, goalValue, goalLat, goalLon);
    }

    public RoomData(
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
            List<RoomMember> participants,
            List<RoomMember> bannedUsers,
            List<RoomMember> recentlyLeftUsers
    ) {
        this(id, title, inviteCode, status, goal, isPublic, entryClosed, broadcastIntervalSec,
                startedAt, finishedAt, ownerId, ownerUsername, participantUsernames, participants,
                bannedUsers, recentlyLeftUsers, "NORMAL", "RUNNING", "NONE", null, null, null);
    }

    public boolean isOwner(Long userId) {
        return userId != null && Objects.equals(ownerId, userId);
    }

    public boolean hasParticipant(Long userId) {
        if (userId == null || participants == null) {
            return false;
        }
        return participants.stream().anyMatch(m -> Objects.equals(m.id(), userId));
    }

    public boolean isMarathon() {
        return "MARATHON".equalsIgnoreCase(roomMode);
    }

    public String effectiveRoomMode() {
        return (roomMode != null && !roomMode.isBlank()) ? roomMode : "NORMAL";
    }

    public String effectiveActivityType() {
        return (activityType != null && !activityType.isBlank()) ? activityType : "RUNNING";
    }

    public String effectiveGoalType() {
        return (goalType != null && !goalType.isBlank()) ? goalType : "NONE";
    }
}
