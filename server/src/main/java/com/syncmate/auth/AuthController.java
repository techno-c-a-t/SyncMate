package com.syncmate.auth;

import com.syncmate.auth.dto.AuthResponse;
import com.syncmate.auth.dto.LoginRequest;
import com.syncmate.auth.dto.LogoutRequest;
import com.syncmate.auth.dto.RefreshRequest;
import com.syncmate.auth.dto.RegisterRequest;
import com.syncmate.auth.google.dto.GoogleAuthUrlResponse;
import com.syncmate.auth.google.dto.GoogleCodeLoginRequest;
import com.syncmate.auth.google.dto.GoogleConfigResponse;
import com.syncmate.auth.google.dto.GoogleIdTokenRequest;
import com.syncmate.auth.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        AuthResponse response = authService.refresh(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody LogoutRequest request) {
        authService.logout(request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout-all")
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal UserPrincipal principal) {
        authService.logoutAll(principal.getId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/google/config")
    public ResponseEntity<GoogleConfigResponse> googleConfig() {
        return ResponseEntity.ok(authService.getGoogleConfig());
    }

    @GetMapping("/google/url")
    public ResponseEntity<GoogleAuthUrlResponse> googleAuthUrl(
            @RequestParam("redirectUri") String redirectUri,
            @RequestParam(name = "platform", defaultValue = "web") String platform
    ) {
        return ResponseEntity.ok(authService.createGoogleAuthUrl(redirectUri, platform));
    }

    @PostMapping("/google/code")
    public ResponseEntity<AuthResponse> loginWithGoogleCode(@Valid @RequestBody GoogleCodeLoginRequest request) {
        return ResponseEntity.ok(authService.loginWithGoogleCode(request));
    }

    @PostMapping("/google")
    public ResponseEntity<AuthResponse> loginWithGoogleIdToken(@Valid @RequestBody GoogleIdTokenRequest request) {
        return ResponseEntity.ok(authService.loginWithGoogleIdToken(request));
    }
}
