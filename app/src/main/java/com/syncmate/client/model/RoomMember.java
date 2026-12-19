package com.syncmate.client.model;

public record RoomMember(
        Long id,
        String username,
        String displayName,
        String avatarColor
) {
    public String effectiveName() {
        return (displayName != null && !displayName.isBlank()) ? displayName : username;
    }
}
