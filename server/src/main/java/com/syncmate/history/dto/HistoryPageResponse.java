package com.syncmate.history.dto;

import java.util.List;

public record HistoryPageResponse(
        List<WorkoutHistorySummaryDto> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        HistoryTotalsDto totals
) {}
