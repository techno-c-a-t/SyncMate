package com.syncmate.common;

import com.syncmate.auth.security.UserPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1")
public class PingController {

    public record PingResponse(String status, String message, Instant timestamp) {
        public PingResponse(String status, String message) {
            this(status, message, Instant.now());
        }
    }

    public record AuthPingResponse(String status, String message, Long userId, String username, Instant timestamp) {
        public AuthPingResponse(String status, String message, Long userId, String username) {
            this(status, message, userId, username, Instant.now());
        }
    }

    @GetMapping("/ping")
    public ResponseEntity<PingResponse> ping() {
        return ResponseEntity.ok(new PingResponse("ok", "pong"));
    }

    @GetMapping("/auth_ping")
    public ResponseEntity<AuthPingResponse> authPing(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(new AuthPingResponse(
                "ok",
                "auth_pong",
                principal.getId(),
                principal.getUsername()
        ));
    }
}
