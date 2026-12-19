package com.syncmate.client.network;

import com.google.protobuf.InvalidProtocolBufferException;
import com.syncmate.client.model.AppModel;
import com.syncmate.client.model.UserSession;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import com.syncmate.telemetry.proto.TelemetryAckProto;
import com.syncmate.telemetry.proto.TelemetryBatchProto;
import com.syncmate.telemetry.proto.WsClientEnvelope;
import com.syncmate.telemetry.proto.WsErrorProto;
import com.syncmate.telemetry.proto.WsServerEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Raw Binary Protobuf WebSocket client for live room telemetry built on JDK 21 java.net.http.WebSocket.
 */
public class TelemetryWsClient {

    private static final Logger log = LoggerFactory.getLogger(TelemetryWsClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(8);

    private final AppModel model;
    private final HttpClient httpClient;
    private final AtomicLong connectionEpoch = new AtomicLong(0);
    private final Object sendLock = new Object();

    private volatile WebSocket webSocket;
    private volatile boolean connected;
    private CompletableFuture<WebSocket> sendChain = CompletableFuture.completedFuture(null);

    private volatile Runnable onConnected;
    private volatile Runnable onDisconnected;
    private volatile Consumer<RoomSnapshotProto> onRoomSnapshot;
    private volatile Consumer<TelemetryAckProto> onTelemetryAck;
    private volatile Consumer<String> onRoomStatus;
    private volatile Consumer<WsErrorProto> onError;

    public TelemetryWsClient(AppModel model) {
        this.model = model;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
    }

    public static URI buildWsUri(String serverBaseUrl, long roomId) {
        String base = (serverBaseUrl == null || serverBaseUrl.isBlank())
                ? AppModel.DEFAULT_SERVER_BASE_URL
                : serverBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/api/v1")) {
            base = base.substring(0, base.length() - "/api/v1".length());
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.startsWith("https://")) {
            base = "wss://" + base.substring("https://".length());
        } else if (base.startsWith("http://")) {
            base = "ws://" + base.substring("http://".length());
        } else if (!base.startsWith("ws://") && !base.startsWith("wss://")) {
            base = "ws://" + base;
        }
        return URI.create(base + "/ws/rooms/" + roomId);
    }

    public void connect(long roomId) {
        UserSession session = model.getSession();
        if (session == null || session.accessToken() == null || session.accessToken().isBlank()) {
            log.warn("[WS] Cannot connect to room {}: no access token", roomId);
            notifyDisconnected();
            return;
        }

        long epoch = connectionEpoch.incrementAndGet();
        closeCurrentSocketQuietly();

        URI uri = buildWsUri(model.getServerBaseUrl(), roomId);
        String tokenType = (session.tokenType() == null || session.tokenType().isBlank())
                ? "Bearer"
                : session.tokenType();

        log.info("[WS] Connecting to {}", uri);
        WebSocket.Builder builder = httpClient.newWebSocketBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .header("Authorization", tokenType + " " + session.accessToken());

        builder.buildAsync(uri, new FrameListener(epoch, roomId))
                .whenComplete((ws, throwable) -> {
                    if (epoch != connectionEpoch.get()) {
                        if (ws != null) {
                            ws.abort();
                        }
                        return;
                    }
                    if (throwable != null) {
                        connected = false;
                        webSocket = null;
                        Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
                        log.warn("[WS] Connection failed for room {}: {}", roomId, cause.getMessage());
                        notifyDisconnected();
                    } else {
                        webSocket = ws;
                        synchronized (sendLock) {
                            sendChain = CompletableFuture.completedFuture(ws);
                        }
                        connected = true;
                        log.info("[WS] Connected to room {}", roomId);
                        Runnable cb = onConnected;
                        if (cb != null) {
                            cb.run();
                        }
                    }
                });
    }

    public void sendBatch(TelemetryBatchProto batch) {
        if (batch == null) {
            return;
        }
        WsClientEnvelope envelope = WsClientEnvelope.newBuilder()
                .setTelemetryBatch(batch)
                .build();
        sendEnvelope(envelope);
    }

    public void sendPing() {
        WsClientEnvelope envelope = WsClientEnvelope.newBuilder()
                .setPingMs(System.currentTimeMillis())
                .build();
        sendEnvelope(envelope);
    }

    private void sendEnvelope(WsClientEnvelope envelope) {
        WebSocket ws = this.webSocket;
        if (!connected || ws == null || ws.isOutputClosed()) {
            return;
        }
        byte[] bytes = envelope.toByteArray();
        synchronized (sendLock) {
            sendChain = sendChain.handle((ignored, ex) -> null)
                    .thenCompose(ignored -> {
                        WebSocket current = this.webSocket;
                        if (!connected || current == null || current.isOutputClosed()) {
                            return CompletableFuture.completedFuture(null);
                        }
                        return current.sendBinary(ByteBuffer.wrap(bytes), true);
                    })
                    .whenComplete((res, ex) -> {
                        if (ex != null) {
                            log.debug("[WS] Failed to send binary frame: {}", ex.getMessage());
                        }
                    });
        }
    }

    public void close() {
        connectionEpoch.incrementAndGet();
        boolean wasConnected = connected;
        connected = false;
        closeCurrentSocketQuietly();
        if (wasConnected) {
            notifyDisconnected();
        }
    }

    public boolean isConnected() {
        return connected && webSocket != null && !webSocket.isOutputClosed();
    }

    private void closeCurrentSocketQuietly() {
        WebSocket existing = this.webSocket;
        this.webSocket = null;
        this.connected = false;
        if (existing != null) {
            try {
                if (!existing.isOutputClosed()) {
                    existing.sendClose(WebSocket.NORMAL_CLOSURE, "client_close");
                }
            } catch (Exception ex) {
                try {
                    existing.abort();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void notifyDisconnected() {
        Runnable cb = onDisconnected;
        if (cb != null) {
            cb.run();
        }
    }

    public void setOnConnected(Runnable onConnected) {
        this.onConnected = onConnected;
    }

    public void setOnDisconnected(Runnable onDisconnected) {
        this.onDisconnected = onDisconnected;
    }

    public void setOnRoomSnapshot(Consumer<RoomSnapshotProto> onRoomSnapshot) {
        this.onRoomSnapshot = onRoomSnapshot;
    }

    public void setOnTelemetryAck(Consumer<TelemetryAckProto> onTelemetryAck) {
        this.onTelemetryAck = onTelemetryAck;
    }

    public void setOnRoomStatus(Consumer<String> onRoomStatus) {
        this.onRoomStatus = onRoomStatus;
    }

    public void setOnError(Consumer<WsErrorProto> onError) {
        this.onError = onError;
    }

    private final class FrameListener implements WebSocket.Listener {

        private final long epoch;
        private final long roomId;
        private final ByteArrayOutputStream binaryBuffer = new ByteArrayOutputStream();

        FrameListener(long epoch, long roomId) {
            this.epoch = epoch;
            this.roomId = roomId;
        }

        @Override
        public void onOpen(WebSocket ws) {
            ws.request(1);
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
            try {
                if (epoch == connectionEpoch.get() && data != null && data.hasRemaining()) {
                    byte[] chunk = new byte[data.remaining()];
                    data.get(chunk);
                    binaryBuffer.write(chunk, 0, chunk.length);
                }
                if (last) {
                    byte[] payload = binaryBuffer.toByteArray();
                    binaryBuffer.reset();
                    if (epoch == connectionEpoch.get() && payload.length > 0) {
                        handleEnvelope(payload);
                    }
                }
            } finally {
                ws.request(1);
            }
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            ws.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            log.info("[WS] Closed for room {} (code={}, reason={})", roomId, statusCode, reason);
            if (epoch == connectionEpoch.get()) {
                connected = false;
                webSocket = null;
                notifyDisconnected();
            }
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            log.warn("[WS] Error for room {}: {}", roomId, error != null ? error.getMessage() : "unknown");
            if (epoch == connectionEpoch.get()) {
                connected = false;
                webSocket = null;
                notifyDisconnected();
            }
        }

        private void handleEnvelope(byte[] payload) {
            WsServerEnvelope envelope;
            try {
                envelope = WsServerEnvelope.parseFrom(payload);
            } catch (InvalidProtocolBufferException ex) {
                log.warn("[WS] Failed to parse WsServerEnvelope ({} bytes): {}", payload.length, ex.getMessage());
                return;
            }

            switch (envelope.getPayloadCase()) {
                case ROOM_SNAPSHOT -> {
                    Consumer<RoomSnapshotProto> cb = onRoomSnapshot;
                    if (cb != null) {
                        cb.accept(envelope.getRoomSnapshot());
                    }
                }
                case TELEMETRY_ACK -> {
                    Consumer<TelemetryAckProto> cb = onTelemetryAck;
                    if (cb != null) {
                        cb.accept(envelope.getTelemetryAck());
                    }
                }
                case ROOM_STATUS -> {
                    Consumer<String> cb = onRoomStatus;
                    if (cb != null) {
                        cb.accept(envelope.getRoomStatus());
                    }
                }
                case ERROR -> {
                    Consumer<WsErrorProto> cb = onError;
                    if (cb != null) {
                        cb.accept(envelope.getError());
                    }
                }
                case PONG_MS -> {
                    long rtt = Math.max(0L, System.currentTimeMillis() - envelope.getPongMs());
                    log.debug("[WS] Pong received for room {} (rtt={} ms)", roomId, rtt);
                }
                case PAYLOAD_NOT_SET -> log.debug("[WS] Empty WsServerEnvelope received");
            }
        }
    }
}
