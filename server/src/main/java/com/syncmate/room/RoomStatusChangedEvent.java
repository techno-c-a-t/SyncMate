package com.syncmate.room;

import java.util.Set;

public record RoomStatusChangedEvent(Long roomId, RoomStatus newStatus) {
    public static final Set<Integer> ALLOWED_BROADCAST_INTERVALS = Set.of(1, 2, 5, 10);
}
