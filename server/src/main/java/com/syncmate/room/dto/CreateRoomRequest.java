package com.syncmate.room.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateRoomRequest(
    @NotBlank(message = "Название комнаты не может быть пустым")
    String title,

    Long ownerId,

    String goal,

    Boolean isPublic,

    Integer broadcastIntervalSec,

    String roomMode,

    String activityType,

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
            Integer broadcastIntervalSec,
            String roomMode,
            String goalType,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        this(title, ownerId, goal, isPublic, broadcastIntervalSec, roomMode, null, goalType, goalValue, goalLat, goalLon);
    }
}
