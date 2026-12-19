package com.syncmate.auth.token;

import com.syncmate.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final int TOKEN_BYTE_LENGTH = 32;

    private final RefreshTokenRepository refreshTokenRepository;
    private final long refreshExpirationMs;
    private final SecureRandom secureRandom = new SecureRandom();

    public record RotatedToken(User user, String rawRefreshToken) {}

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            @Value("${jwt.refresh-expiration-ms:2592000000}") long refreshExpirationMs
    ) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshExpirationMs = refreshExpirationMs;
    }

    @Transactional
    public String issue(User user) {
        String rawToken = generateRawToken();
        String tokenHash = sha256Hex(rawToken);
        Instant expiresAt = Instant.now().plusMillis(refreshExpirationMs);

        refreshTokenRepository.save(new RefreshToken(tokenHash, user, expiresAt));
        log.debug("Issued refresh token for userId={}", user.getId());
        return rawToken;
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public RotatedToken rotate(String rawRefreshToken) {
        String tokenHash = sha256Hex(rawRefreshToken);
        RefreshToken stored = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> {
                    log.warn("Refresh token rotation failed: unknown token");
                    return new InvalidTokenException("Недействительный refresh-токен");
                });

        if (stored.isRevoked()) {
            // Защита от повторного использования (token reuse): отзываем все сессии пользователя
            Long userId = stored.getUser().getId();
            log.warn("SECURITY: Refresh token reuse detected for userId={}", userId);
            refreshTokenRepository.revokeAllActiveByUserId(userId);
            throw new InvalidTokenException("Refresh-токен уже был использован или отозван. Все сессии сброшены");
        }

        if (stored.isExpired()) {
            stored.setRevoked(true);
            log.warn("Refresh token expired for userId={}", stored.getUser().getId());
            throw new InvalidTokenException("Срок действия refresh-токена истек");
        }

        // Ротация: старый токен сжигаем, выпускаем новый
        stored.setRevoked(true);
        User user = stored.getUser();
        String newRawToken = issue(user);
        log.info("Rotated refresh token for userId={}", user.getId());

        return new RotatedToken(user, newRawToken);
    }

    @Transactional
    public void revoke(String rawRefreshToken) {
        String tokenHash = sha256Hex(rawRefreshToken);
        refreshTokenRepository.findByTokenHash(tokenHash)
                .ifPresent(token -> {
                    token.setRevoked(true);
                    log.debug("Revoked refresh token for userId={}", token.getUser().getId());
                });
    }

    @Transactional
    public void revokeAllForUser(Long userId) {
        refreshTokenRepository.revokeAllActiveByUserId(userId);
        log.debug("Revoked all active refresh tokens for userId={}", userId);
    }

    private String generateRawToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
