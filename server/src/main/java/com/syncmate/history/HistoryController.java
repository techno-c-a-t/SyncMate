package com.syncmate.history;

import com.syncmate.auth.security.UserPrincipal;
import com.syncmate.history.dto.HistoryPageResponse;
import com.syncmate.history.dto.WorkoutHistoryDetailDto;
import com.syncmate.telemetry.dto.TrackCoordDto;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/history")
public class HistoryController {

    private final HistoryService historyService;

    public HistoryController(HistoryService historyService) {
        this.historyService = historyService;
    }

    @GetMapping
    public ResponseEntity<HistoryPageResponse> listHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(historyService.getUserHistory(principal.getId(), page, size));
    }

    @GetMapping("/{roomId}")
    public ResponseEntity<WorkoutHistoryDetailDto> getWorkoutDetail(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long roomId
    ) {
        return ResponseEntity.ok(historyService.getWorkoutDetail(roomId, principal.getId()));
    }

    @GetMapping("/{roomId}/track")
    public ResponseEntity<List<TrackCoordDto>> getWorkoutTrack(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long roomId,
            @RequestParam(name = "userId", required = false) Long userId
    ) {
        return ResponseEntity.ok(historyService.getWorkoutTrack(roomId, principal.getId(), userId));
    }
}
