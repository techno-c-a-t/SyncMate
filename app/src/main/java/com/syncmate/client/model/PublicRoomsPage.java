package com.syncmate.client.model;

import java.util.List;

public record PublicRoomsPage(
        List<String> inviteCodes,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {}
