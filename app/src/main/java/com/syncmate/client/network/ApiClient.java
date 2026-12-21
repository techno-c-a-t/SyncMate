package com.syncmate.client.network;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.google.protobuf.InvalidProtocolBufferException;
import com.syncmate.client.model.*;
import com.syncmate.client.network.ApiContracts.*;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

public class ApiClient {

    private static final Logger log = LoggerFactory.getLogger(ApiClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final AppModel model;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public ApiClient(AppModel model) {
        this.model = model;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    public PingResponse ping() {
        return send("GET", "/ping", null, false, PingResponse.class);
    }

    public AuthPingResponse authPing() {
        return send("GET", "/auth_ping", null, true, AuthPingResponse.class);
    }

    public UserSession register(String username, String password) {
        AuthResponse response = send("POST", "/auth/register", new RegisterRequest(username, password), false, AuthResponse.class);
        UserSession session = toSession(response);
        model.setSession(session);
        return session;
    }

    public UserSession login(String username, String password) {
        AuthResponse response = send("POST", "/auth/login", new LoginRequest(username, password), false, AuthResponse.class);
        UserSession session = toSession(response);
        model.setSession(session);
        return session;
    }

    public GoogleConfigResponse getGoogleAuthConfig() {
        return send("GET", "/auth/google/config", null, false, GoogleConfigResponse.class);
    }

    public GoogleAuthUrlResponse getGoogleAuthUrl(String redirectUri) {
        String encoded = URLEncoder.encode(redirectUri, StandardCharsets.UTF_8);
        return send("GET", "/auth/google/url?platform=desktop&redirectUri=" + encoded, null, false, GoogleAuthUrlResponse.class);
    }

    public UserSession loginWithGoogleCode(String code, String redirectUri, String state) {
        AuthResponse response = send("POST", "/auth/google/code",
                new GoogleCodeLoginRequest(code, redirectUri, state), false, AuthResponse.class);
        UserSession session = toSession(response);
        model.setSession(session);
        return session;
    }

    public HistoryPageResponse getHistory(int page, int size) {
        return send("GET", "/history?page=" + page + "&size=" + size, null, true, HistoryPageResponse.class);
    }

    public WorkoutHistoryDetailDto getHistoryDetail(Long roomId) {
        return send("GET", "/history/" + roomId, null, true, WorkoutHistoryDetailDto.class);
    }

    public List<TrackCoordDto> getHistoryTrack(Long roomId, Long userId) {
        String suffix = userId != null ? "?userId=" + userId : "";
        TrackCoordDto[] arr = send("GET", "/history/" + roomId + "/track" + suffix, null, true, TrackCoordDto[].class);
        return arr != null ? List.of(arr) : List.of();
    }

    public UserSession refresh() {
        UserSession current = model.getSession();
        if (current == null || current.refreshToken() == null || current.refreshToken().isBlank()) {
            throw new ApiException(401, "NO_REFRESH_TOKEN", "No refresh token available");
        }
        AuthResponse response = send("POST", "/auth/refresh", new RefreshRequest(current.refreshToken()), false, AuthResponse.class);
        UserSession updated = toSession(response);
        model.setSession(updated);
        return updated;
    }

    public void logout() {
        UserSession current = model.getSession();
        if (current != null && current.refreshToken() != null && !current.refreshToken().isBlank()) {
            send("POST", "/auth/logout", new LogoutRequest(current.refreshToken()), false, Void.class);
        }
        model.clearSession();
    }

    public void logoutAll() {
        send("POST", "/auth/logout-all", null, true, Void.class);
        model.clearSession();
    }

    // --- Profile & Users ---

    public UserProfile getMyProfile() {
        UserProfileResponse response = send("GET", "/users/me", null, true, UserProfileResponse.class);
        return toUserProfile(response);
    }

    public UserProfile updateMyProfile(String displayName, String bio, String avatarColor, String favoriteActivity) {
        return updateMyProfile(displayName, bio, avatarColor, favoriteActivity, null);
    }

    public UserProfile updateMyProfile(
            String displayName,
            String bio,
            String avatarColor,
            String favoriteActivity,
            Double weightKg
    ) {
        UserProfileResponse response = send("PUT", "/users/me",
                new UpdateProfileRequest(displayName, bio, avatarColor, favoriteActivity, weightKg),
                true, UserProfileResponse.class);
        return toUserProfile(response);
    }

    public UserProfile getUserProfile(Long userId) {
        UserProfileResponse response = send("GET", "/users/" + userId, null, true, UserProfileResponse.class);
        return toUserProfile(response);
    }

    public List<UserSummary> searchUsers(String query) {
        String encoded = URLEncoder.encode(query != null ? query : "", StandardCharsets.UTF_8);
        List<UserSummaryResponse> list = sendList("GET", "/users/search?q=" + encoded, null, true, new TypeReference<>() {});
        return list.stream()
                .map(u -> new UserSummary(u.id(), u.username(), u.displayName(), u.avatarColor()))
                .toList();
    }

    // --- Friends ---

    public List<FriendData> getFriends() {
        List<FriendDto> list = sendList("GET", "/friends", null, true, new TypeReference<>() {});
        return list.stream()
                .map(f -> new FriendData(f.userId(), f.username(), f.displayName(), f.avatarColor(), f.friendsSince()))
                .toList();
    }

    public FriendRequestsData getFriendRequests() {
        FriendRequestsResponse resp = send("GET", "/friends/requests", null, true, FriendRequestsResponse.class);
        List<FriendRequestData> incoming = resp.incoming() == null ? List.of()
                : resp.incoming().stream().map(ApiClient::toFriendRequest).toList();
        List<FriendRequestData> outgoing = resp.outgoing() == null ? List.of()
                : resp.outgoing().stream().map(ApiClient::toFriendRequest).toList();
        return new FriendRequestsData(incoming, outgoing);
    }

    public FriendRequestData sendFriendRequest(String username) {
        String encoded = URLEncoder.encode(username, StandardCharsets.UTF_8);
        FriendRequestDto dto = send("POST", "/friends/request/" + encoded, null, true, FriendRequestDto.class);
        return toFriendRequest(dto);
    }

    public FriendData acceptFriendRequest(Long requestId) {
        FriendDto dto = send("POST", "/friends/requests/" + requestId + "/accept", null, true, FriendDto.class);
        return new FriendData(dto.userId(), dto.username(), dto.displayName(), dto.avatarColor(), dto.friendsSince());
    }

    public void declineFriendRequest(Long requestId) {
        send("POST", "/friends/requests/" + requestId + "/decline", null, true, Void.class);
    }

    public void removeFriend(Long friendUserId) {
        send("DELETE", "/friends/" + friendUserId, null, true, Void.class);
    }

    // --- Rooms, Open Rooms, Invites & Moderation ---

    public RoomData createRoom(String title, String goal) {
        return createRoom(title, goal, false, 2);
    }

    public RoomData createRoom(String title, String goal, boolean isPublic) {
        return createRoom(title, goal, isPublic, 2);
    }

    public RoomData createRoom(String title, String goal, boolean isPublic, int broadcastIntervalSec) {
        return createRoom(title, goal, isPublic, broadcastIntervalSec, "NORMAL", "NONE", null, null, null);
    }

    public RoomData createRoom(
            String title,
            String goal,
            boolean isPublic,
            int broadcastIntervalSec,
            String roomMode,
            String goalType,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        return createRoom(title, goal, isPublic, broadcastIntervalSec, roomMode, "RUNNING", goalType, goalValue, goalLat, goalLon);
    }

    public RoomData createRoom(
            String title,
            String goal,
            boolean isPublic,
            int broadcastIntervalSec,
            String roomMode,
            String activityType,
            String goalType,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        UserSession current = model.getSession();
        Long ownerId = current != null ? current.userId() : null;
        int normalizedInterval = broadcastIntervalSec > 0 ? broadcastIntervalSec : 2;
        String normalizedMode = (roomMode != null && !roomMode.isBlank()) ? roomMode : "NORMAL";
        String normalizedActivity = (activityType != null && !activityType.isBlank()) ? activityType : "RUNNING";
        String normalizedGoalType = (goalType != null && !goalType.isBlank()) ? goalType : "NONE";
        RoomResponse response = send("POST", "/rooms",
                new CreateRoomRequest(
                        title,
                        ownerId,
                        goal,
                        isPublic,
                        normalizedInterval,
                        normalizedMode,
                        normalizedActivity,
                        normalizedGoalType,
                        goalValue,
                        goalLat,
                        goalLon
                ),
                true, RoomResponse.class);
        return toRoomData(response);
    }

    public PublicRoomsPage getPublicRoomCodes(int page, int size, String query) {
        String encodedQ = URLEncoder.encode(query != null ? query : "", StandardCharsets.UTF_8);
        PublicRoomsPageResponse resp = send("GET", "/rooms/public?page=" + page + "&size=" + size + "&q=" + encodedQ,
                null, true, PublicRoomsPageResponse.class);
        return new PublicRoomsPage(
                resp.inviteCodes() != null ? resp.inviteCodes() : List.of(),
                resp.page(), resp.size(), resp.totalElements(), resp.totalPages(), resp.hasNext());
    }

    public RoomData getRoomById(Long roomId) {
        RoomResponse response = send("GET", "/rooms/" + roomId, null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public Optional<RoomData> getMyActiveRoom() {
        RoomResponse response = send("GET", "/rooms/my", null, true, RoomResponse.class);
        return response == null ? Optional.empty() : Optional.of(toRoomData(response));
    }

    public RoomData getRoomByCode(String inviteCode) {
        String encoded = URLEncoder.encode(inviteCode, StandardCharsets.UTF_8);
        RoomResponse response = send("GET", "/rooms/join/" + encoded, null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData joinRoom(String inviteCode) {
        String encoded = URLEncoder.encode(inviteCode, StandardCharsets.UTF_8);
        RoomResponse response = send("POST", "/rooms/join/" + encoded, null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData leaveRoom(Long roomId) {
        RoomResponse response = send("POST", "/rooms/" + roomId + "/leave", null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData startWorkout(Long roomId) {
        RoomResponse response = send("POST", "/rooms/" + roomId + "/start", null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData finishWorkout(Long roomId) {
        RoomResponse response = send("POST", "/rooms/" + roomId + "/finish", null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData updateGoal(Long roomId, String goal) {
        return updateGoal(roomId, goal, null, null, null, null);
    }

    public RoomData updateGoal(
            Long roomId,
            String goal,
            String goalType,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        RoomResponse response = send("PUT", "/rooms/" + roomId + "/goal",
                new UpdateGoalRequest(goal, goalType, goalValue, goalLat, goalLon), true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData kickUser(Long roomId, Long targetUserId) {
        RoomResponse response = send("POST", "/rooms/" + roomId + "/kick/" + targetUserId, null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData banUser(Long roomId, Long targetUserId) {
        RoomResponse response = send("POST", "/rooms/" + roomId + "/ban/" + targetUserId, null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData unbanUser(Long roomId, Long targetUserId) {
        RoomResponse response = send("DELETE", "/rooms/" + roomId + "/ban/" + targetUserId, null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData transferOwner(Long roomId, Long newOwnerId) {
        RoomResponse response = send("POST", "/rooms/" + roomId + "/transfer-owner/" + newOwnerId, null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData setEntryClosed(Long roomId, boolean entryClosed) {
        RoomResponse response = send("PUT", "/rooms/" + roomId + "/entry", new UpdateEntryRequest(entryClosed), true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomData updateBroadcastInterval(Long roomId, int broadcastIntervalSec) {
        RoomResponse response = send("PUT", "/rooms/" + roomId + "/broadcast-interval",
                new UpdateBroadcastIntervalRequest(broadcastIntervalSec), true, RoomResponse.class);
        return toRoomData(response);
    }

    public RoomSnapshotProto getTelemetrySnapshotProto(Long roomId) {
        byte[] bytes = executeHttpBytes("GET", "/rooms/" + roomId + "/telemetry/snapshot", "application/x-protobuf", true, true);
        if (bytes == null || bytes.length == 0) {
            return RoomSnapshotProto.newBuilder().setRoomId(roomId).build();
        }
        try {
            return RoomSnapshotProto.parseFrom(bytes);
        } catch (InvalidProtocolBufferException e) {
            throw new ApiException(200, "PROTO_DESERIALIZATION_ERROR", "Failed to parse telemetry snapshot protobuf", e);
        }
    }

    public void pausePersonal(Long roomId) {
        send("POST", "/rooms/" + roomId + "/telemetry/pause", null, true, Void.class);
    }

    public void resumePersonal(Long roomId) {
        send("POST", "/rooms/" + roomId + "/telemetry/resume", null, true, Void.class);
    }

    public void finishPersonal(Long roomId) {
        send("POST", "/rooms/" + roomId + "/telemetry/finish-personal", null, true, Void.class);
    }

    public RoomInviteData sendRoomInvite(Long roomId, Long friendUserId) {
        RoomInviteResponse resp = send("POST", "/rooms/" + roomId + "/invites/" + friendUserId, null, true, RoomInviteResponse.class);
        return toRoomInvite(resp);
    }

    public List<RoomInviteData> getIncomingRoomInvites() {
        List<RoomInviteResponse> list = sendList("GET", "/rooms/invites/incoming", null, true, new TypeReference<>() {});
        return list.stream().map(ApiClient::toRoomInvite).toList();
    }

    public RoomData acceptRoomInvite(Long inviteId) {
        RoomResponse response = send("POST", "/rooms/invites/" + inviteId + "/accept", null, true, RoomResponse.class);
        return toRoomData(response);
    }

    public void declineRoomInvite(Long inviteId) {
        send("POST", "/rooms/invites/" + inviteId + "/decline", null, true, Void.class);
    }

    // --- Room Chat ---

    public List<ChatMessageData> getChatMessages(Long roomId, Long afterId) {
        String path = "/rooms/" + roomId + "/messages" + (afterId != null && afterId > 0 ? "?afterId=" + afterId : "");
        List<ChatMessageResponse> list = sendList("GET", path, null, true, new TypeReference<>() {});
        return list.stream()
                .map(m -> new ChatMessageData(m.id(), m.roomId(), m.senderId(), m.senderUsername(),
                        m.senderDisplayName(), m.senderAvatarColor(), m.content(), m.createdAt()))
                .toList();
    }

    public ChatMessageData sendChatMessage(Long roomId, String content) {
        ChatMessageResponse m = send("POST", "/rooms/" + roomId + "/messages",
                new SendMessageRequest(content), true, ChatMessageResponse.class);
        return new ChatMessageData(m.id(), m.roomId(), m.senderId(), m.senderUsername(),
                m.senderDisplayName(), m.senderAvatarColor(), m.content(), m.createdAt());
    }

    // --- HTTP Core ---

    private <T> T send(String method, String path, Object body, boolean authenticated, Class<T> responseType) {
        String raw = executeHttp(method, path, body, authenticated, true);
        if (responseType == Void.class || raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, responseType);
        } catch (IOException e) {
            throw new ApiException(200, "DESERIALIZATION_ERROR", "Failed to parse response body", e);
        }
    }

    private <T> T sendList(String method, String path, Object body, boolean authenticated, TypeReference<T> typeRef) {
        String raw = executeHttp(method, path, body, authenticated, true);
        try {
            return objectMapper.readValue(raw, typeRef);
        } catch (IOException e) {
            throw new ApiException(200, "DESERIALIZATION_ERROR", "Failed to parse list response body", e);
        }
    }

    private String executeHttp(
            String method,
            String path,
            Object body,
            boolean authenticated,
            boolean allowRefreshRetry
    ) {
        long startNanos = System.nanoTime();
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(model.getServerBaseUrl() + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json");

        if (authenticated) {
            UserSession session = model.getSession();
            if (session != null && session.accessToken() != null && !session.accessToken().isBlank()) {
                String tokenType = (session.tokenType() == null || session.tokenType().isBlank())
                        ? "Bearer"
                        : session.tokenType();
                builder.header("Authorization", tokenType + " " + session.accessToken());
            }
        }

        HttpRequest.BodyPublisher bodyPublisher;
        if (body != null) {
            try {
                String json = objectMapper.writeValueAsString(body);
                builder.header("Content-Type", "application/json");
                bodyPublisher = HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new ApiException(0, "SERIALIZATION_ERROR", "Failed to serialize request body", e);
            }
        } else {
            bodyPublisher = HttpRequest.BodyPublishers.noBody();
        }

        builder.method(method, bodyPublisher);

        HttpResponse<String> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.warn("[HTTP] {} {} -> INTERRUPTED ({} ms)", method, path, elapsedMs);
            throw new ApiException(0, "INTERRUPTED", "Request interrupted", e);
        } catch (IOException e) {
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.warn("[HTTP] {} {} -> NETWORK_ERROR ({} ms): {}", method, path, elapsedMs, e.getMessage());
            throw new ApiException(0, "NETWORK_ERROR", "Network error: " + e.getMessage(), e);
        }

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        int status = response.statusCode();
        log.info("[HTTP] {} {} -> {} ({} ms)", method, path, status, elapsedMs);

        if (status == 401 && authenticated && allowRefreshRetry) {
            UserSession session = model.getSession();
            if (session != null && session.refreshToken() != null && !session.refreshToken().isBlank()) {
                refresh();
                return executeHttp(method, path, body, true, false);
            }
        }

        if (status >= 200 && status < 300) {
            return response.body();
        }

        throw parseError(status, response.body());
    }

    private byte[] executeHttpBytes(
            String method,
            String path,
            String acceptHeader,
            boolean authenticated,
            boolean allowRefreshRetry
    ) {
        long startNanos = System.nanoTime();
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(model.getServerBaseUrl() + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", acceptHeader);

        if (authenticated) {
            UserSession session = model.getSession();
            if (session != null && session.accessToken() != null && !session.accessToken().isBlank()) {
                String tokenType = (session.tokenType() == null || session.tokenType().isBlank())
                        ? "Bearer"
                        : session.tokenType();
                builder.header("Authorization", tokenType + " " + session.accessToken());
            }
        }

        builder.method(method, HttpRequest.BodyPublishers.noBody());

        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.warn("[HTTP] {} {} -> INTERRUPTED ({} ms)", method, path, elapsedMs);
            throw new ApiException(0, "INTERRUPTED", "Request interrupted", e);
        } catch (IOException e) {
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.warn("[HTTP] {} {} -> NETWORK_ERROR ({} ms): {}", method, path, elapsedMs, e.getMessage());
            throw new ApiException(0, "NETWORK_ERROR", "Network error: " + e.getMessage(), e);
        }

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        int status = response.statusCode();
        log.info("[HTTP] {} {} -> {} ({} ms, {} bytes)", method, path, status, elapsedMs,
                response.body() != null ? response.body().length : 0);

        if (status == 401 && authenticated && allowRefreshRetry) {
            UserSession session = model.getSession();
            if (session != null && session.refreshToken() != null && !session.refreshToken().isBlank()) {
                refresh();
                return executeHttpBytes(method, path, acceptHeader, true, false);
            }
        }

        if (status >= 200 && status < 300) {
            return response.body();
        }

        String errorBody = response.body() != null ? new String(response.body(), StandardCharsets.UTF_8) : "";
        throw parseError(status, errorBody);
    }

    private ApiException parseError(int status, String body) {
        if (body != null && !body.isBlank()) {
            try {
                ErrorResponse error = objectMapper.readValue(body, ErrorResponse.class);
                if (error != null && error.message() != null) {
                    return new ApiException(status, error.errorCode(), error.message());
                }
            } catch (IOException ignored) {
            }
        }
        return new ApiException(status, "HTTP_" + status, "HTTP request failed with status " + status);
    }

    private static UserSession toSession(AuthResponse response) {
        return new UserSession(
                response.accessToken(),
                response.refreshToken(),
                response.tokenType(),
                response.expiresIn(),
                response.userId(),
                response.username()
        );
    }

    private static UserProfile toUserProfile(UserProfileResponse r) {
        Double weight = (r.weightKg() != null && Double.isFinite(r.weightKg()) && r.weightKg() > 0.0)
                ? r.weightKg()
                : 70.0;
        return new UserProfile(
                r.id(), r.username(), r.displayName(), r.bio(), r.avatarColor(), r.favoriteActivity(), weight, r.createdAt()
        );
    }

    private static FriendRequestData toFriendRequest(FriendRequestDto dto) {
        return new FriendRequestData(
                dto.requestId(), dto.userId(), dto.username(), dto.displayName(),
                dto.avatarColor(), dto.status(), dto.createdAt()
        );
    }

    private static RoomInviteData toRoomInvite(RoomInviteResponse r) {
        return new RoomInviteData(
                r.id(), r.roomId(), r.roomTitle(), r.inviteCode(), r.isPublic(),
                r.senderId(), r.senderUsername(), r.senderDisplayName(), r.status(), r.createdAt()
        );
    }

    private static RoomMember toRoomMember(RoomMemberDto m) {
        return new RoomMember(m.id(), m.username(), m.displayName(), m.avatarColor());
    }

    private static RoomData toRoomData(RoomResponse response) {
        int interval = response.broadcastIntervalSec() > 0 ? response.broadcastIntervalSec() : 2;
        String roomMode = (response.roomMode() != null && !response.roomMode().isBlank()) ? response.roomMode() : "NORMAL";
        String activityType = (response.activityType() != null && !response.activityType().isBlank()) ? response.activityType() : "RUNNING";
        String goalType = (response.goalType() != null && !response.goalType().isBlank()) ? response.goalType() : "NONE";
        return new RoomData(
                response.id(),
                response.title(),
                response.inviteCode(),
                response.status(),
                response.goal(),
                response.isPublic(),
                response.entryClosed(),
                interval,
                response.startedAt(),
                response.finishedAt(),
                response.ownerId(),
                response.ownerUsername(),
                response.participantUsernames() != null ? response.participantUsernames() : List.of(),
                response.participants() != null ? response.participants().stream().map(ApiClient::toRoomMember).toList() : List.of(),
                response.bannedUsers() != null ? response.bannedUsers().stream().map(ApiClient::toRoomMember).toList() : List.of(),
                response.recentlyLeftUsers() != null ? response.recentlyLeftUsers().stream().map(ApiClient::toRoomMember).toList() : List.of(),
                roomMode,
                activityType,
                goalType,
                response.goalValue(),
                response.goalLat(),
                response.goalLon()
        );
    }
}
