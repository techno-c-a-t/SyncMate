package com.syncmate.room.dto;

public record UpdateGoalRequest(
    String goal,
    String goalType,
    Double goalValue,
    Double goalLat,
    Double goalLon
) {}
