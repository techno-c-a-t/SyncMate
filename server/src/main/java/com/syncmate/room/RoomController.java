package com.syncmate.room;

import com.syncmate.auth.security.UserPrincipal;
import com.syncmate.room.dto.*;
import com.syncmate.room.exception.RoomNotFoundException;
import com.syncmate.room.security.RoomLookupRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/rooms")
public class RoomController {

    private final RoomService roomService;
    private final RoomInviteService roomInviteService;
    private final RoomLookupRateLimiter rateLimiter;

    public RoomController(
            RoomService roomService,
            RoomInviteService roomInviteService,
            RoomLookupRateLimiter rateLimiter
    ) {
        this.roomService = roomService;
        this.roomInviteService = roomInviteService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping
    public ResponseEntity<RoomResponse> createRoom(
            @Valid @RequestBody CreateRoomRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.createRoom(request, requireUserId(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/public")
    public ResponseEntity<PublicRoomsPageResponse> getPublicRooms(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false, defaultValue = "") String q,
            @AuthenticationPrincipal UserPrincipal principal,
            HttpServletRequest servletRequest) {
        requireUserId(principal);
        rateLimiter.checkPublicBrowse(rateLimitKey(principal, servletRequest));
        return ResponseEntity.ok(roomService.getPublicRoomCodes(page, size, q));
    }

    @GetMapping("/my")
    public ResponseEntity<RoomResponse> getMyActiveRoom(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long effectiveUserId = requireUserId(principal);
        return roomService.getMyActiveRoom(effectiveUserId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/{roomId}")
    public ResponseEntity<RoomResponse> getRoomById(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.getRoomByIdForUser(roomId, requireUserId(principal));
        return ResponseEntity.ok(response);
    }

    @GetMapping("/join/{inviteCode}")
    public ResponseEntity<RoomResponse> getRoomByInviteCode(
            @PathVariable String inviteCode,
            @AuthenticationPrincipal UserPrincipal principal,
            HttpServletRequest servletRequest) {
        requireUserId(principal);
        String key = rateLimitKey(principal, servletRequest);
        rateLimiter.checkBeforeCodeLookup(key, inviteCode);
        try {
            RoomResponse response = roomService.getRoomByCode(inviteCode);
            return ResponseEntity.ok(response);
        } catch (RoomNotFoundException ex) {
            rateLimiter.recordMiss(key);
            throw ex;
        }
    }

    @PostMapping("/join/{inviteCode}")
    public ResponseEntity<RoomResponse> joinRoom(
            @PathVariable String inviteCode,
            @RequestBody(required = false) JoinRoomRequest request,
            @AuthenticationPrincipal UserPrincipal principal,
            HttpServletRequest servletRequest) {
        Long effectiveUserId = requireUserId(principal);
        String key = rateLimitKey(principal, servletRequest);
        rateLimiter.checkBeforeCodeLookup(key, inviteCode);
        try {
            RoomResponse response = roomService.joinRoom(inviteCode, effectiveUserId);
            return ResponseEntity.ok(response);
        } catch (RoomNotFoundException ex) {
            rateLimiter.recordMiss(key);
            throw ex;
        }
    }

    @PostMapping("/{roomId}/leave")
    public ResponseEntity<RoomResponse> leaveRoom(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.leaveRoom(roomId, requireUserId(principal));
        return ResponseEntity.ok(response);
    }

    @PostMapping("/join/{inviteCode}/leave")
    public ResponseEntity<RoomResponse> leaveRoomByCode(
            @PathVariable String inviteCode,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.leaveRoomByCode(inviteCode, requireUserId(principal));
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{roomId}/start")
    public ResponseEntity<RoomResponse> startWorkout(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.startWorkout(roomId, requireUserId(principal));
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{roomId}/finish")
    public ResponseEntity<RoomResponse> finishWorkout(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.finishWorkout(roomId, requireUserId(principal));
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{roomId}/goal")
    public ResponseEntity<RoomResponse> setGoal(
            @PathVariable Long roomId,
            @Valid @RequestBody UpdateGoalRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.setGoal(
                roomId, requireUserId(principal), request.goal(), request.goalType(), request.goalValue(), request.goalLat(), request.goalLon());
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{roomId}/goal")
    public ResponseEntity<RoomResponse> updateGoal(
            @PathVariable Long roomId,
            @Valid @RequestBody UpdateGoalRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.setGoal(
                roomId, requireUserId(principal), request.goal(), request.goalType(), request.goalValue(), request.goalLat(), request.goalLon());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{roomId}/kick/{targetUserId}")
    public ResponseEntity<RoomResponse> kickUser(
            @PathVariable Long roomId,
            @PathVariable Long targetUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roomService.kickUser(roomId, requireUserId(principal), targetUserId));
    }

    @PostMapping("/{roomId}/ban/{targetUserId}")
    public ResponseEntity<RoomResponse> banUser(
            @PathVariable Long roomId,
            @PathVariable Long targetUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomResponse response = roomService.banUser(roomId, requireUserId(principal), targetUserId);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{roomId}/ban/{targetUserId}")
    public ResponseEntity<RoomResponse> unbanUserDelete(
            @PathVariable Long roomId,
            @PathVariable Long targetUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roomService.unbanUser(roomId, principal.getId(), targetUserId));
    }

    @PostMapping("/{roomId}/unban/{targetUserId}")
    public ResponseEntity<RoomResponse> unbanUserPost(
            @PathVariable Long roomId,
            @PathVariable Long targetUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roomService.unbanUser(roomId, principal.getId(), targetUserId));
    }

    @PostMapping("/{roomId}/transfer-owner/{newOwnerId}")
    public ResponseEntity<RoomResponse> transferOwner(
            @PathVariable Long roomId,
            @PathVariable Long newOwnerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roomService.transferOwner(roomId, principal.getId(), newOwnerId));
    }

    @PutMapping("/{roomId}/entry")
    public ResponseEntity<RoomResponse> setEntryClosed(
            @PathVariable Long roomId,
            @RequestBody UpdateEntryRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roomService.setEntryClosed(roomId, principal.getId(), request.entryClosed()));
    }

    @PutMapping("/{roomId}/broadcast-interval")
    public ResponseEntity<RoomResponse> setBroadcastInterval(
            @PathVariable Long roomId,
            @RequestBody UpdateBroadcastIntervalRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roomService.setBroadcastInterval(roomId, principal.getId(), request.broadcastIntervalSec()));
    }

    @PostMapping("/{roomId}/invites/{friendUserId}")
    public ResponseEntity<RoomInviteResponse> sendInvite(
            @PathVariable Long roomId,
            @PathVariable Long friendUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomInviteResponse response = roomInviteService.sendInvite(roomId, principal.getId(), friendUserId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/invites/incoming")
    public ResponseEntity<List<RoomInviteResponse>> getIncomingInvites(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roomInviteService.getIncomingInvites(principal.getId()));
    }

    @PostMapping("/invites/{inviteId}/accept")
    public ResponseEntity<RoomResponse> acceptInvite(
            @PathVariable Long inviteId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roomInviteService.acceptInvite(inviteId, principal.getId()));
    }

    @PostMapping("/invites/{inviteId}/decline")
    public ResponseEntity<Void> declineInvite(
            @PathVariable Long inviteId,
            @AuthenticationPrincipal UserPrincipal principal) {
        roomInviteService.declineInvite(inviteId, principal.getId());
        return ResponseEntity.noContent().build();
    }

    private static Long requireUserId(UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new org.springframework.security.authentication.BadCredentialsException("Требуется авторизация");
        }
        return principal.getId();
    }

    private static String rateLimitKey(UserPrincipal principal, HttpServletRequest request) {
        if (principal != null && principal.getId() != null) {
            return "user:" + principal.getId();
        }
        String ip = request != null ? request.getRemoteAddr() : "unknown";
        return "ip:" + ip;
    }
}
