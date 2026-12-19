package com.syncmate.auth.google;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.syncmate.auth.token.InvalidTokenException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class HttpGoogleOAuthClient implements GoogleOAuthClient {

    private static final Logger log = LoggerFactory.getLogger(HttpGoogleOAuthClient.class);
    private static final String GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String GOOGLE_JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> VALID_ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private final ObjectMapper objectMapper;
    private final String clientId;
    private final String clientSecret;
    private final String desktopClientId;
    private final String desktopClientSecret;
    private final String androidClientId;
    private final HttpClient httpClient;

    private volatile Map<String, PublicKey> jwksCache = new ConcurrentHashMap<>();
    private volatile Instant jwksFetchedAt = Instant.EPOCH;

    public HttpGoogleOAuthClient(
            ObjectMapper objectMapper,
            @Value("${syncmate.auth.google.client-id:}") String clientId,
            @Value("${syncmate.auth.google.client-secret:}") String clientSecret,
            @Value("${syncmate.auth.google.desktop-client-id:}") String desktopClientId,
            @Value("${syncmate.auth.google.desktop-client-secret:}") String desktopClientSecret,
            @Value("${syncmate.auth.google.android-client-id:}") String androidClientId
    ) {
        this.objectMapper = objectMapper;
        this.clientId = clientId != null ? clientId.trim() : "";
        this.clientSecret = clientSecret != null ? clientSecret.trim() : "";
        this.desktopClientId = desktopClientId != null ? desktopClientId.trim() : "";
        this.desktopClientSecret = desktopClientSecret != null ? desktopClientSecret.trim() : "";
        this.androidClientId = androidClientId != null ? androidClientId.trim() : "";
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(6))
                .build();
    }

    @Override
    public boolean isConfigured() {
        return !clientId.isEmpty() || !desktopClientId.isEmpty() || !androidClientId.isEmpty();
    }

    @Override
    public boolean isWebCodeFlowEnabled() {
        return !clientId.isEmpty() && !clientSecret.isEmpty();
    }

    @Override
    public boolean isDesktopCodeFlowEnabled() {
        return !desktopClientId.isEmpty() && !desktopClientSecret.isEmpty();
    }

    @Override
    public String getPrimaryClientId() {
        return !clientId.isEmpty() ? clientId : (!desktopClientId.isEmpty() ? desktopClientId : androidClientId);
    }

    @Override
    public String getClientIdForPlatform(String platform) {
        if ("desktop".equalsIgnoreCase(platform) && !desktopClientId.isEmpty()) {
            return desktopClientId;
        }
        return getPrimaryClientId();
    }

    @Override
    public GoogleUserInfo exchangeCodeAndVerify(String code, String redirectUri, String platform) {
        boolean useDesktop = "desktop".equalsIgnoreCase(platform);
        String activeId = useDesktop ? desktopClientId : clientId;
        String activeSecret = useDesktop ? desktopClientSecret : clientSecret;
        if (activeId.isEmpty() || activeSecret.isEmpty()) {
            throw new IllegalStateException(useDesktop
                    ? "Google OAuth2 для ПК не настроен на сервере (укажите GOOGLE_DESKTOP_CLIENT_ID и GOOGLE_DESKTOP_CLIENT_SECRET)"
                    : "Google OAuth2 для веба не настроен на сервере (укажите GOOGLE_CLIENT_ID и GOOGLE_CLIENT_SECRET)");
        }
        try {
            String form = "code=" + enc(code)
                    + "&client_id=" + enc(activeId)
                    + "&client_secret=" + enc(activeSecret)
                    + "&redirect_uri=" + enc(redirectUri)
                    + "&grant_type=authorization_code";

            HttpRequest req = HttpRequest.newBuilder(URI.create(GOOGLE_TOKEN_URL))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode json = objectMapper.readTree(res.body());
            if (res.statusCode() < 200 || res.statusCode() >= 300 || !json.hasNonNull("id_token")) {
                String errDesc = json.path("error_description").asText(json.path("error").asText("Google token exchange failed"));
                log.warn("Google token exchange failed: status={}, detail={}", res.statusCode(), errDesc);
                throw new InvalidTokenException("Не удалось завершить вход через Google: " + errDesc);
            }
            return verifyIdToken(json.get("id_token").asText());
        } catch (InvalidTokenException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Google code exchange error", ex);
            throw new InvalidTokenException("Ошибка обращения к Google OAuth2");
        }
    }

    @Override
    public GoogleUserInfo verifyIdToken(String idToken) {
        if (!isConfigured()) {
            throw new IllegalStateException("Google OAuth2 не настроен на сервере");
        }
        if (idToken == null || idToken.isBlank()) {
            throw new InvalidTokenException("Пустой Google id_token");
        }
        try {
            String kid = extractKid(idToken);
            PublicKey key = resolvePublicKey(kid);
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(idToken)
                    .getPayload();

            String issuer = claims.getIssuer();
            if (issuer == null || !VALID_ISSUERS.contains(issuer)) {
                throw new InvalidTokenException("Неверный издатель токена Google");
            }

            Set<String> allowedAud = new HashSet<>();
            if (!clientId.isEmpty()) allowedAud.add(clientId);
            if (!desktopClientId.isEmpty()) allowedAud.add(desktopClientId);
            if (!androidClientId.isEmpty()) allowedAud.add(androidClientId);
            Set<String> tokenAud = claims.getAudience();
            if (tokenAud == null || tokenAud.stream().noneMatch(allowedAud::contains)) {
                throw new InvalidTokenException("Google токен выпущен для другого приложения");
            }

            String sub = claims.getSubject();
            String email = claims.get("email", String.class);
            Boolean emailVerified = claims.get("email_verified", Boolean.class);
            String name = claims.get("name", String.class);
            if (sub == null || sub.isBlank() || email == null || email.isBlank() || !Boolean.TRUE.equals(emailVerified)) {
                throw new InvalidTokenException("Google аккаунт не содержит подтверждённый email");
            }
            return new GoogleUserInfo(sub, email, true, name);
        } catch (InvalidTokenException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Google id_token verification failed: {}", ex.getMessage());
            throw new InvalidTokenException("Недействительный или просроченный токен Google");
        }
    }

    private String extractKid(String jwt) throws Exception {
        String[] parts = jwt.split("\\.");
        if (parts.length != 3) {
            throw new InvalidTokenException("Некорректный формат JWT от Google");
        }
        byte[] headerBytes = Base64.getUrlDecoder().decode(parts[0]);
        JsonNode header = objectMapper.readTree(headerBytes);
        String kid = header.path("kid").asText("");
        if (kid.isBlank()) {
            throw new InvalidTokenException("В заголовке токена Google отсутствует kid");
        }
        return kid;
    }

    private PublicKey resolvePublicKey(String kid) throws Exception {
        boolean stale = Duration.between(jwksFetchedAt, Instant.now()).toMinutes() >= 60;
        PublicKey key = stale ? null : jwksCache.get(kid);
        if (key == null) {
            refreshJwks();
            key = jwksCache.get(kid);
        }
        if (key == null) {
            throw new InvalidTokenException("Ключ подписи Google не найден (kid=" + kid + ")");
        }
        return key;
    }

    private synchronized void refreshJwks() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(GOOGLE_JWKS_URL))
                .timeout(Duration.ofSeconds(6))
                .GET()
                .build();
        HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IllegalStateException("Google JWKS status " + res.statusCode());
        }
        JsonNode root = objectMapper.readTree(res.body());
        JsonNode keys = root.path("keys");
        Map<String, PublicKey> next = new HashMap<>();
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        for (JsonNode k : keys) {
            if (!"RSA".equals(k.path("kty").asText())) continue;
            String kid = k.path("kid").asText("");
            String nB64 = k.path("n").asText("");
            String eB64 = k.path("e").asText("");
            if (kid.isBlank() || nB64.isBlank() || eB64.isBlank()) continue;
            BigInteger modulus = new BigInteger(1, Base64.getUrlDecoder().decode(nB64));
            BigInteger exponent = new BigInteger(1, Base64.getUrlDecoder().decode(eB64));
            next.put(kid, rsa.generatePublic(new RSAPublicKeySpec(modulus, exponent)));
        }
        this.jwksCache = new ConcurrentHashMap<>(next);
        this.jwksFetchedAt = Instant.now();
    }

    private static String enc(String val) {
        return URLEncoder.encode(val, StandardCharsets.UTF_8);
    }
}
