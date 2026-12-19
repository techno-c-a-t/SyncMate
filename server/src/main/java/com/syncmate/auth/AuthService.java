package com.syncmate.auth;

import com.syncmate.auth.dto.AuthResponse;
import com.syncmate.auth.dto.LoginRequest;
import com.syncmate.auth.dto.LogoutRequest;
import com.syncmate.auth.dto.RefreshRequest;
import com.syncmate.auth.dto.RegisterRequest;
import com.syncmate.auth.google.GoogleOAuthClient;
import com.syncmate.auth.google.GoogleUserInfo;
import com.syncmate.auth.google.dto.GoogleAuthUrlResponse;
import com.syncmate.auth.google.dto.GoogleCodeLoginRequest;
import com.syncmate.auth.google.dto.GoogleConfigResponse;
import com.syncmate.auth.google.dto.GoogleIdTokenRequest;
import com.syncmate.auth.token.InvalidTokenException;
import com.syncmate.auth.token.JwtService;
import com.syncmate.auth.token.RefreshTokenService;
import com.syncmate.user.AuthProvider;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String GOOGLE_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final GoogleOAuthClient googleOAuthClient;
    private final List<String> allowedRedirectOrigins;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            GoogleOAuthClient googleOAuthClient,
            @Value("${syncmate.auth.google.allowed-redirect-origins:}") String allowedRedirectOriginsRaw
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.googleOAuthClient = googleOAuthClient;
        this.allowedRedirectOrigins = Arrays.stream((allowedRedirectOriginsRaw != null ? allowedRedirectOriginsRaw : "").split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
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

        if (!user.hasLocalPassword()) {
            log.warn("Local login rejected for Google-only userId={}, username={}", user.getId(), user.getUsername());
            throw new BadCredentialsException("Этот аккаунт зарегистрирован через Google. Используйте «Войти через Google».");
        }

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

    public GoogleConfigResponse getGoogleConfig() {
        return new GoogleConfigResponse(
                googleOAuthClient.isConfigured(),
                googleOAuthClient.getPrimaryClientId(),
                googleOAuthClient.isWebCodeFlowEnabled(),
                googleOAuthClient.isDesktopCodeFlowEnabled()
        );
    }

    public GoogleAuthUrlResponse createGoogleAuthUrl(String redirectUri, String rawPlatform) {
        String platform = normalizePlatform(rawPlatform);
        if ("desktop".equals(platform)) {
            if (!googleOAuthClient.isDesktopCodeFlowEnabled()) {
                throw new IllegalStateException("Google OAuth2 для ПК не настроен на сервере");
            }
        } else if (!googleOAuthClient.isWebCodeFlowEnabled()) {
            throw new IllegalStateException("Google OAuth2 для веба не настроен на сервере");
        }
        String validatedRedirect = validateRedirectUri(redirectUri);
        String nonce = UUID.randomUUID().toString();
        String state = jwtService.generateOAuthStateToken(validatedRedirect, nonce, platform);

        String authUrl = GOOGLE_AUTH_ENDPOINT
                + "?client_id=" + enc(googleOAuthClient.getClientIdForPlatform(platform))
                + "&redirect_uri=" + enc(validatedRedirect)
                + "&response_type=code"
                + "&scope=" + enc("openid email profile")
                + "&access_type=online"
                + "&prompt=select_account"
                + "&state=" + enc(state);
        return new GoogleAuthUrlResponse(authUrl, state);
    }

    @Transactional
    public AuthResponse loginWithGoogleCode(GoogleCodeLoginRequest request) {
        String validatedRedirect = validateRedirectUri(request.redirectUri());
        String platform = jwtService.extractValidOAuthStatePlatform(request.state(), validatedRedirect);
        if (platform == null) {
            throw new InvalidTokenException("Недействительный или истёкший OAuth2 state");
        }
        GoogleUserInfo googleUser = googleOAuthClient.exchangeCodeAndVerify(request.code(), validatedRedirect, platform);
        return loginOrRegisterGoogleUser(googleUser);
    }

    private static String normalizePlatform(String rawPlatform) {
        if (rawPlatform == null) return "web";
        String lower = rawPlatform.trim().toLowerCase(Locale.ROOT);
        if ("desktop".equals(lower) || "mobile".equals(lower)) {
            return lower;
        }
        return "web";
    }

    @Transactional
    public AuthResponse loginWithGoogleIdToken(GoogleIdTokenRequest request) {
        GoogleUserInfo googleUser = googleOAuthClient.verifyIdToken(request.idToken());
        return loginOrRegisterGoogleUser(googleUser);
    }

    private AuthResponse loginOrRegisterGoogleUser(GoogleUserInfo info) {
        if (info == null || !info.emailVerified() || info.sub() == null || info.email() == null) {
            throw new InvalidTokenException("Google аккаунт не подтвердил email");
        }
        String normalizedEmail = info.email().trim().toLowerCase(Locale.ROOT);

        // 1. Вход существующего Google-пользователя по неизменяемому google_sub
        Optional<User> bySub = userRepository.findByGoogleSub(info.sub());
        if (bySub.isPresent()) {
            User user = bySub.get();
            if (user.getEmail() == null || !user.getEmail().equalsIgnoreCase(normalizedEmail)) {
                user.setEmail(normalizedEmail);
                user = userRepository.save(user);
            }
            log.info("Google user logged in: userId={}, username={}", user.getId(), user.getUsername());
            return issueTokenPair(user);
        }

        // 2. Автопривязка, если пользователь с таким подтверждённым email уже существует
        Optional<User> byEmail = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (byEmail.isPresent()) {
            User existing = byEmail.get();
            existing.setGoogleSub(info.sub());
            if (existing.getAuthProvider() == AuthProvider.LOCAL) {
                existing.setAuthProvider(AuthProvider.BOTH);
            }
            if ((existing.getDisplayName() == null || existing.getDisplayName().isBlank())
                    && info.name() != null && !info.name().isBlank()) {
                existing.setDisplayName(trimDisplayName(info.name()));
            }
            User saved = userRepository.save(existing);
            log.info("Google account linked & logged in: userId={}, username={}", saved.getId(), saved.getUsername());
            return issueTokenPair(saved);
        }

        // 3. Первичная авто-регистрация нового пользователя через Google
        String username = generateUniqueUsername(normalizedEmail, info.name());
        String unusablePassword = passwordEncoder.encode("oauth2:" + UUID.randomUUID() + ":" + UUID.randomUUID());
        User created = new User(username, unusablePassword);
        created.setEmail(normalizedEmail);
        created.setGoogleSub(info.sub());
        created.setAuthProvider(AuthProvider.GOOGLE);
        if (info.name() != null && !info.name().isBlank()) {
            created.setDisplayName(trimDisplayName(info.name()));
        }
        User saved = userRepository.save(created);
        log.info("New user auto-registered via Google: userId={}, username={}", saved.getId(), saved.getUsername());
        return issueTokenPair(saved);
    }

    private String generateUniqueUsername(String email, String displayName) {
        String rawSeed = email.contains("@") ? email.substring(0, email.indexOf('@')) : (displayName != null ? displayName : "runner");
        String cleaned = rawSeed.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_").replaceAll("_+", "_");
        cleaned = cleaned.replaceAll("^_+|_+$", "");
        if (cleaned.length() < 3) {
            cleaned = "runner_" + cleaned;
        }
        if (cleaned.length() > 26) {
            cleaned = cleaned.substring(0, 26);
        }
        if (!userRepository.existsByUsername(cleaned)) {
            return cleaned;
        }
        for (int attempt = 0; attempt < 20; attempt++) {
            String suffix = "_" + UUID.randomUUID().toString().substring(0, 4);
            String candidate = (cleaned.length() > 27 ? cleaned.substring(0, 27) : cleaned) + suffix;
            if (!userRepository.existsByUsername(candidate)) {
                return candidate;
            }
        }
        return "runner_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private static String trimDisplayName(String name) {
        String trimmed = name.trim();
        return trimmed.length() > 60 ? trimmed.substring(0, 60) : trimmed;
    }

    private String validateRedirectUri(String redirectUri) {
        if (redirectUri == null || redirectUri.isBlank()) {
            throw new IllegalArgumentException("redirectUri обязателен");
        }
        URI uri;
        try {
            uri = URI.create(redirectUri.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Некорректный redirectUri");
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Неподдерживаемая схема redirectUri");
        }
        boolean isLoopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host);
        if ("http".equalsIgnoreCase(scheme) && !isLoopback && allowedRedirectOrigins.isEmpty()) {
            throw new IllegalArgumentException("Для внешнего redirectUri требуется HTTPS");
        }
        if (!isLoopback && !allowedRedirectOrigins.isEmpty()) {
            String origin = scheme.toLowerCase(Locale.ROOT) + "://" + host.toLowerCase(Locale.ROOT)
                    + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
            boolean allowed = allowedRedirectOrigins.stream().anyMatch(o -> o.equalsIgnoreCase(origin));
            if (!allowed) {
                throw new IllegalArgumentException("Origin redirectUri не разрешён настройками сервера");
            }
        }
        return uri.toString();
    }

    private static String enc(String val) {
        return URLEncoder.encode(val, StandardCharsets.UTF_8);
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
