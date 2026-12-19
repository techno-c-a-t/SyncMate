package com.syncmate.telemetry.ws;

import com.syncmate.auth.token.JwtService;
import com.syncmate.room.Room;
import com.syncmate.room.RoomRepository;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Optional;

@Component
public class TelemetryHandshakeInterceptor implements HandshakeInterceptor {

    private static final Logger log = LoggerFactory.getLogger(TelemetryHandshakeInterceptor.class);

    public static final String ATTR_USER_ID = "userId";
    public static final String ATTR_USERNAME = "username";
    public static final String ATTR_ROOM_ID = "roomId";

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final RoomRepository roomRepository;

    public TelemetryHandshakeInterceptor(
            JwtService jwtService,
            UserRepository userRepository,
            RoomRepository roomRepository
    ) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.roomRepository = roomRepository;
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes
    ) {
        Long roomId = extractRoomId(request.getURI().getPath());
        if (roomId == null) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }

        String token = extractToken(request);
        if (token == null || token.isBlank() || !jwtService.isAccessTokenValid(token)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        String username;
        try {
            username = jwtService.extractUsername(token);
        } catch (Exception ex) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        User user = userOpt.get();

        if (!roomRepository.existsById(roomId)) {
            response.setStatusCode(HttpStatus.NOT_FOUND);
            return false;
        }
        boolean isParticipant = roomRepository.existsByIdAndParticipants_Id(roomId, user.getId());
        if (!isParticipant) {
            log.warn("WS handshake rejected (not participant): roomId={}, userId={}", roomId, user.getId());
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }

        attributes.put(ATTR_USER_ID, user.getId());
        attributes.put(ATTR_USERNAME, user.getUsername());
        attributes.put(ATTR_ROOM_ID, roomId);
        return true;
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception
    ) {
        // No-op
    }

    private static Long extractRoomId(String path) {
        if (path == null) {
            return null;
        }
        String[] parts = path.split("/");
        if (parts.length == 0) {
            return null;
        }
        try {
            return Long.parseLong(parts[parts.length - 1]);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String extractToken(ServerHttpRequest request) {
        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7).trim();
        }
        return UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams()
                .getFirst("token");
    }
}
