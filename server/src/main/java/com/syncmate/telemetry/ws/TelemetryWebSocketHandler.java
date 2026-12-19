package com.syncmate.telemetry.ws;

import com.google.protobuf.InvalidProtocolBufferException;
import com.syncmate.room.exception.InvalidRoomStateException;
import com.syncmate.room.exception.RoomAccessDeniedException;
import com.syncmate.room.exception.RoomNotFoundException;
import com.syncmate.telemetry.TelemetryService;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import com.syncmate.telemetry.proto.TelemetryAckProto;
import com.syncmate.telemetry.proto.WsClientEnvelope;
import com.syncmate.telemetry.proto.WsErrorProto;
import com.syncmate.telemetry.proto.WsServerEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class TelemetryWebSocketHandler extends AbstractWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(TelemetryWebSocketHandler.class);

    private static final int MAX_FRAME_BYTES = 32_768;
    private static final long RATE_WINDOW_MS = 10_000L;
    private static final int RATE_WARN_LIMIT = 15;
    private static final int RATE_DISCONNECT_LIMIT = 35;

    private final TelemetryService telemetryService;
    private final TelemetryBroadcastCoordinator coordinator;
    private final ConcurrentHashMap<String, Deque<Long>> sessionRates = new ConcurrentHashMap<>();

    public TelemetryWebSocketHandler(
            TelemetryService telemetryService,
            TelemetryBroadcastCoordinator coordinator
    ) {
        this.telemetryService = telemetryService;
        this.coordinator = coordinator;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Long roomId = (Long) session.getAttributes().get(TelemetryHandshakeInterceptor.ATTR_ROOM_ID);
        if (roomId == null) {
            return;
        }
        coordinator.registerSession(roomId, session);
        try {
            RoomSnapshotProto initial = telemetryService.buildRoomSnapshotProto(roomId);
            coordinator.sendEnvelope(session, WsServerEnvelope.newBuilder().setRoomSnapshot(initial).build());
        } catch (Exception ex) {
            log.warn("Failed to send initial snapshot to session={}: {}", session.getId(), ex.getMessage());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long roomId = (Long) session.getAttributes().get(TelemetryHandshakeInterceptor.ATTR_ROOM_ID);
        if (roomId != null) {
            coordinator.unregisterSession(roomId, session);
        }
        sessionRates.remove(session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        if (checkFloodAndDisconnect(session)) {
            return;
        }
        sendError(session, "BINARY_REQUIRED", "Используйте бинарный формат Protobuf (WsClientEnvelope)");
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) throws Exception {
        if (checkFloodAndDisconnect(session)) {
            return;
        }

        ByteBuffer buf = message.getPayload();
        int len = buf.remaining();
        if (len == 0 || len > MAX_FRAME_BYTES) {
            sendError(session, "INVALID_FRAME_SIZE", "Недопустимый размер фрейма (макс. 32 КБ)");
            return;
        }

        byte[] bytes = new byte[len];
        buf.get(bytes);

        WsClientEnvelope envelope;
        try {
            envelope = WsClientEnvelope.parseFrom(bytes);
        } catch (InvalidProtocolBufferException ex) {
            sendError(session, "INVALID_PROTOBUF", "Повреждённый Protobuf-фрейм");
            return;
        }

        Long roomId = (Long) session.getAttributes().get(TelemetryHandshakeInterceptor.ATTR_ROOM_ID);
        Long userId = (Long) session.getAttributes().get(TelemetryHandshakeInterceptor.ATTR_USER_ID);
        if (roomId == null || userId == null) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }

        switch (envelope.getPayloadCase()) {
            case TELEMETRY_BATCH -> {
                try {
                    TelemetryAckProto ack = telemetryService.ingestBatch(roomId, userId, envelope.getTelemetryBatch());
                    coordinator.sendEnvelope(session, WsServerEnvelope.newBuilder().setTelemetryAck(ack).build());
                } catch (InvalidRoomStateException ex) {
                    sendError(session, "INVALID_ROOM_STATE", ex.getMessage());
                } catch (RoomAccessDeniedException ex) {
                    sendError(session, "ACCESS_DENIED", ex.getMessage());
                } catch (RoomNotFoundException ex) {
                    sendError(session, "ROOM_NOT_FOUND", ex.getMessage());
                } catch (IllegalArgumentException ex) {
                    sendError(session, "BAD_REQUEST", ex.getMessage());
                }
            }
            case PING_MS -> coordinator.sendEnvelope(
                    session,
                    WsServerEnvelope.newBuilder().setPongMs(System.currentTimeMillis()).build()
            );
            case PAYLOAD_NOT_SET -> sendError(session, "EMPTY_ENVELOPE", "Пустое сообщение");
        }
    }

    private boolean checkFloodAndDisconnect(WebSocketSession session) throws Exception {
        long now = System.currentTimeMillis();
        Deque<Long> deque = sessionRates.computeIfAbsent(session.getId(), k -> new ArrayDeque<>());
        int count;
        synchronized (deque) {
            long cutoff = now - RATE_WINDOW_MS;
            while (!deque.isEmpty() && deque.peekFirst() <= cutoff) {
                deque.pollFirst();
            }
            deque.addLast(now);
            count = deque.size();
        }
        if (count > RATE_DISCONNECT_LIMIT) {
            log.warn("Closing WS session={} due to flood ({} msgs / {}ms)", session.getId(), count, RATE_WINDOW_MS);
            session.close(CloseStatus.POLICY_VIOLATION);
            return true;
        }
        if (count > RATE_WARN_LIMIT) {
            sendError(session, "RATE_LIMIT_EXCEEDED", "Слишком частая отправка WS-сообщений");
            return true;
        }
        return false;
    }

    private void sendError(WebSocketSession session, String code, String msg) {
        WsServerEnvelope err = WsServerEnvelope.newBuilder()
                .setError(WsErrorProto.newBuilder().setErrorCode(code).setMessage(msg))
                .build();
        coordinator.sendEnvelope(session, err);
    }
}
