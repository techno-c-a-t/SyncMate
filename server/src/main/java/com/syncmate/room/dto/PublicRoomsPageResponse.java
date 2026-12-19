package com.syncmate.room.dto;

import java.util.List;

public record PublicRoomsPageResponse(
        List<String> inviteCodes,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {}
