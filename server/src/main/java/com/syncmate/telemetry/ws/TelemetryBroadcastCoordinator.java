package com.syncmate.telemetry.ws;

import com.syncmate.room.RoomMemberRemovedEvent;
import com.syncmate.room.RoomStatus;
import com.syncmate.room.RoomStatusChangedEvent;
import com.syncmate.telemetry.TelemetryService;
import com.syncmate.telemetry.TelemetryUpdatedEvent;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import com.syncmate.telemetry.proto.WsServerEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class TelemetryBroadcastCoordinator {

    private static final Logger log = LoggerFactory.getLogger(TelemetryBroadcastCoordinator.class);

    private final TelemetryService telemetryService;
    private final ConcurrentHashMap<Long, Set<WebSocketSession>> roomSessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> dirtyRooms = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> lastBroadcastMs = new ConcurrentHashMap<>();

    public TelemetryBroadcastCoordinator(TelemetryService telemetryService) {
        this.telemetryService = telemetryService;
    }

    public void registerSession(Long roomId, WebSocketSession session) {
        roomSessions.computeIfAbsent(roomId, k -> ConcurrentHashMap.newKeySet()).add(session);
        log.info("WS registered: roomId={}, sessionId={}", roomId, session.getId());
    }

    public void unregisterSession(Long roomId, WebSocketSession session) {
        Set<WebSocketSession> sessions = roomSessions.get(roomId);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                roomSessions.remove(roomId, sessions);
                dirtyRooms.remove(roomId);
                lastBroadcastMs.remove(roomId);
            }
        }
        log.info("WS unregistered: roomId={}, sessionId={}", roomId, session.getId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onTelemetryUpdated(TelemetryUpdatedEvent event) {
        if (event != null && event.roomId() != null) {
            dirtyRooms.put(event.roomId(), Boolean.TRUE);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRoomMemberRemoved(RoomMemberRemovedEvent event) {
        if (event == null || event.roomId() == null || event.userId() == null) {
            return;
        }
        Set<WebSocketSession> sessions = roomSessions.get(event.roomId());
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        for (WebSocketSession session : sessions) {
            Object uid = session.getAttributes().get(TelemetryHandshakeInterceptor.ATTR_USER_ID);
            if (event.userId().equals(uid)) {
                unregisterSession(event.roomId(), session);
                synchronized (session) {
                    try {
                        if (session.isOpen()) {
                            session.close(CloseStatus.POLICY_VIOLATION);
                        }
                    } catch (IOException ex) {
                        log.debug("Error closing removed member WS session={}: {}", session.getId(), ex.getMessage());
                    }
                }
            }
        }
        dirtyRooms.put(event.roomId(), Boolean.TRUE);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRoomStatusChanged(RoomStatusChangedEvent event) {
        if (event == null || event.roomId() == null) {
            return;
        }
        Long roomId = event.roomId();
        Set<WebSocketSession> sessions = roomSessions.get(roomId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        WsServerEnvelope statusEnv = WsServerEnvelope.newBuilder()
                .setRoomStatus(event.newStatus().name())
                .build();
        broadcastEnvelope(sessions, statusEnv);

        if (event.newStatus() == RoomStatus.FINISHED || event.newStatus() == RoomStatus.TRAINING) {
            try {
                RoomSnapshotProto snapshot = telemetryService.buildRoomSnapshotProto(roomId);
                broadcastEnvelope(sessions, WsServerEnvelope.newBuilder().setRoomSnapshot(snapshot).build());
                dirtyRooms.put(roomId, Boolean.FALSE);
                lastBroadcastMs.put(roomId, System.currentTimeMillis());
            } catch (Exception ex) {
                log.warn("Failed to broadcast status snapshot for roomId={}: {}", roomId, ex.getMessage());
            }
        }
    }

    @Scheduled(fixedRate = 1000)
    public void tick() {
        long now = System.currentTimeMillis();
        for (var entry : roomSessions.entrySet()) {
            Long roomId = entry.getKey();
            Set<WebSocketSession> sessions = entry.getValue();
            if (sessions == null || sessions.isEmpty()) {
                continue;
            }
            if (!Boolean.TRUE.equals(dirtyRooms.get(roomId))) {
                continue; // No changes -> stay silent so mobile radio can sleep
            }
            int intervalSec = telemetryService.getBroadcastIntervalSec(roomId);
            long lastMs = lastBroadcastMs.getOrDefault(roomId, 0L);
            if (now - lastMs < intervalSec * 1000L) {
                continue;
            }

            dirtyRooms.put(roomId, Boolean.FALSE);
            lastBroadcastMs.put(roomId, now);
            try {
                RoomSnapshotProto snapshot = telemetryService.buildRoomSnapshotProto(roomId);
                WsServerEnvelope envelope = WsServerEnvelope.newBuilder()
                        .setRoomSnapshot(snapshot)
                        .build();
                broadcastEnvelope(sessions, envelope);
            } catch (Exception ex) {
                log.warn("Tick broadcast failed for roomId={}: {}", roomId, ex.getMessage());
            }
        }
    }

    public void sendEnvelope(WebSocketSession session, WsServerEnvelope envelope) {
        if (session == null || !session.isOpen()) {
            return;
        }
        BinaryMessage msg = new BinaryMessage(envelope.toByteArray());
        synchronized (session) {
            try {
                if (session.isOpen()) {
                    session.sendMessage(msg);
                }
            } catch (IOException ex) {
                log.debug("Failed to send WS binary frame to session={}: {}", session.getId(), ex.getMessage());
            }
        }
    }

    private void broadcastEnvelope(Set<WebSocketSession> sessions, WsServerEnvelope envelope) {
        byte[] payload = envelope.toByteArray();
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                continue;
            }
            synchronized (session) {
                try {
                    if (session.isOpen()) {
                        session.sendMessage(new BinaryMessage(payload));
                    }
                } catch (IOException ex) {
                    log.debug("Broadcast WS send error session={}: {}", session.getId(), ex.getMessage());
                }
            }
        }
    }
}
