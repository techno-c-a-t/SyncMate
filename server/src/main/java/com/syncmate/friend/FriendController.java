package com.syncmate.friend;

import com.syncmate.auth.security.UserPrincipal;
import com.syncmate.friend.dto.FriendDto;
import com.syncmate.friend.dto.FriendRequestDto;
import com.syncmate.friend.dto.FriendRequestsResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/friends")
public class FriendController {

    private final FriendService friendService;

    public FriendController(FriendService friendService) {
        this.friendService = friendService;
    }

    @GetMapping
    public ResponseEntity<List<FriendDto>> getFriends(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(friendService.getFriends(principal.getId()));
    }

    @GetMapping("/requests")
    public ResponseEntity<FriendRequestsResponse> getFriendRequests(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(friendService.getFriendRequests(principal.getId()));
    }

    @PostMapping("/request/{username}")
    public ResponseEntity<FriendRequestDto> sendFriendRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String username) {
        FriendRequestDto dto = friendService.sendRequest(principal.getId(), username);
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    @PostMapping("/requests/{requestId}/accept")
    public ResponseEntity<FriendDto> acceptRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long requestId) {
        return ResponseEntity.ok(friendService.acceptRequest(principal.getId(), requestId));
    }

    @PostMapping("/requests/{requestId}/decline")
    public ResponseEntity<Void> declineRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long requestId) {
        friendService.declineOrCancelRequest(principal.getId(), requestId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{friendUserId}")
    public ResponseEntity<Void> removeFriend(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long friendUserId) {
        friendService.removeFriend(principal.getId(), friendUserId);
        return ResponseEntity.noContent().build();
    }
}
