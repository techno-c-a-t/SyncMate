package com.syncmate.auth.token;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

@Service
public class JwtService {

    private static final String TOKEN_TYPE_CLAIM = "type";
    private static final String ACCESS_TOKEN_TYPE = "access";
    private static final String OAUTH_STATE_TYPE = "oauth_state";

    private final SecretKey key;
    private final long accessExpirationMs;

    public JwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-expiration-ms:900000}") long accessExpirationMs
    ) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessExpirationMs = accessExpirationMs;
    }

    public String generateAccessToken(Long userId, String username) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put(TOKEN_TYPE_CLAIM, ACCESS_TOKEN_TYPE);
        return Jwts.builder()
                .claims(claims)
                .subject(username)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + accessExpirationMs))
                .signWith(key)
                .compact();
    }

    public String generateOAuthStateToken(String redirectUri, String nonce, String platform) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(TOKEN_TYPE_CLAIM, OAUTH_STATE_TYPE);
        claims.put("redirectUri", redirectUri);
        claims.put("nonce", nonce);
        claims.put("platform", platform != null ? platform : "web");
        return Jwts.builder()
                .claims(claims)
                .subject("google_oauth")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 600_000L))
                .signWith(key)
                .compact();
    }

    public String extractValidOAuthStatePlatform(String stateToken, String expectedRedirectUri) {
        try {
            Claims claims = extractAllClaims(stateToken);
            String type = claims.get(TOKEN_TYPE_CLAIM, String.class);
            String redirectUri = claims.get("redirectUri", String.class);
            if (!OAUTH_STATE_TYPE.equals(type)
                    || expectedRedirectUri == null
                    || !expectedRedirectUri.equals(redirectUri)
                    || claims.getExpiration().before(new Date())) {
                return null;
            }
            String platform = claims.get("platform", String.class);
            return platform != null && !platform.isBlank() ? platform : "web";
        } catch (Exception e) {
            return null;
        }
    }

    public long getAccessExpirationSeconds() {
        return accessExpirationMs / 1000L;
    }

    public String extractUsername(String token) {
        return extractAllClaims(token).getSubject();
    }

    public Long extractUserId(String token) {
        Object userIdObj = extractAllClaims(token).get("userId");
        if (userIdObj instanceof Number number) {
            return number.longValue();
        }
        return null;
    }

    public boolean isAccessTokenValid(String token) {
        try {
            Claims claims = extractAllClaims(token);
            String type = claims.get(TOKEN_TYPE_CLAIM, String.class);
            return ACCESS_TOKEN_TYPE.equals(type) && !claims.getExpiration().before(new Date());
        } catch (Exception e) {
            return false;
        }
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
