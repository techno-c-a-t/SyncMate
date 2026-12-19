package com.syncmate.auth;

import com.syncmate.auth.dto.AuthResponse;
import com.syncmate.auth.dto.LoginRequest;
import com.syncmate.auth.dto.LogoutRequest;
import com.syncmate.auth.dto.RefreshRequest;
import com.syncmate.auth.dto.RegisterRequest;
import com.syncmate.auth.token.InvalidTokenException;
import com.syncmate.auth.token.JwtService;
import com.syncmate.auth.token.RefreshTokenService;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenService refreshTokenService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            log.warn("Registration failed: username '{}' already taken", request.username());
            throw new IllegalArgumentException("Имя пользователя '" + request.username() + "' уже занято");
        }

        String encodedPassword = passwordEncoder.encode(request.password());
        User savedUser = userRepository.save(new User(request.username(), encodedPassword));
        log.info("User registered: userId={}, username={}", savedUser.getId(), savedUser.getUsername());

        return issueTokenPair(savedUser);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByUsername(request.username())
                .orElseThrow(() -> {
                    log.warn("Login failed: unknown username={}", request.username());
                    return new BadCredentialsException("Неверное имя пользователя или пароль");
                });

        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            log.warn("Login failed: invalid password for userId={}, username={}", user.getId(), user.getUsername());
            throw new BadCredentialsException("Неверное имя пользователя или пароль");
        }

        log.info("User logged in: userId={}, username={}", user.getId(), user.getUsername());
        return issueTokenPair(user);
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public AuthResponse refresh(RefreshRequest request) {
        RefreshTokenService.RotatedToken rotated = refreshTokenService.rotate(request.refreshToken());
        User user = rotated.user();
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getUsername());
        log.info("Token refreshed: userId={}, username={}", user.getId(), user.getUsername());

        return new AuthResponse(
                accessToken,
                rotated.rawRefreshToken(),
                jwtService.getAccessExpirationSeconds(),
                user.getId(),
                user.getUsername()
        );
    }

    @Transactional
    public void logout(LogoutRequest request) {
        refreshTokenService.revoke(request.refreshToken());
        log.info("User logged out (single session)");
    }

    @Transactional
    public void logoutAll(Long userId) {
        refreshTokenService.revokeAllForUser(userId);
        log.info("User logged out from all sessions: userId={}", userId);
    }

    private AuthResponse issueTokenPair(User user) {
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getUsername());
        String refreshToken = refreshTokenService.issue(user);

        return new AuthResponse(
                accessToken,
                refreshToken,
                jwtService.getAccessExpirationSeconds(),
                user.getId(),
                user.getUsername()
        );
    }
}
