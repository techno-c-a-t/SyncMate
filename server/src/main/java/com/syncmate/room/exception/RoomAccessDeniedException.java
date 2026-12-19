package com.syncmate.room.exception;

public class RoomAccessDeniedException extends RuntimeException {
    public RoomAccessDeniedException(String message) {
        super(message);
    }
}
