package com.syncmate.telemetry;

import com.google.protobuf.InvalidProtocolBufferException;
import com.syncmate.auth.security.UserPrincipal;
import com.syncmate.telemetry.dto.RoomSnapshotDto;
import com.syncmate.telemetry.dto.TelemetryBatchJsonRequest;
import com.syncmate.telemetry.dto.TelemetryIngestResponse;
import com.syncmate.telemetry.dto.TrackCoordDto;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import com.syncmate.telemetry.proto.TelemetryAckProto;
import com.syncmate.telemetry.proto.TelemetryBatchProto;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/rooms/{roomId}/telemetry")
public class TelemetryController {

    public static final String PROTOBUF_MEDIA_TYPE = "application/x-protobuf";

    private final TelemetryService telemetryService;

    public TelemetryController(TelemetryService telemetryService) {
        this.telemetryService = telemetryService;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TelemetryIngestResponse> ingestJson(
            @PathVariable Long roomId,
            @RequestBody TelemetryBatchJsonRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(telemetryService.ingestJsonBatch(roomId, principal.getId(), request));
    }

    @PostMapping(consumes = PROTOBUF_MEDIA_TYPE, produces = PROTOBUF_MEDIA_TYPE)
    public ResponseEntity<byte[]> ingestProtobuf(
            @PathVariable Long roomId,
            @RequestBody byte[] rawBody,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (rawBody == null || rawBody.length == 0 || rawBody.length > 32_768) {
            throw new IllegalArgumentException("Некорректный размер бинарного батча телеметрии");
        }
        try {
            TelemetryBatchProto batch = TelemetryBatchProto.parseFrom(rawBody);
            TelemetryAckProto ack = telemetryService.ingestBatch(roomId, principal.getId(), batch);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(PROTOBUF_MEDIA_TYPE))
                    .body(ack.toByteArray());
        } catch (InvalidProtocolBufferException ex) {
            throw new IllegalArgumentException("Невалидный формат Protobuf: " + ex.getMessage());
        }
    }

    @GetMapping(value = "/snapshot", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RoomSnapshotDto> getSnapshotJson(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomSnapshotProto proto = telemetryService.getSnapshotForParticipant(roomId, principal.getId());
        return ResponseEntity.ok(telemetryService.toSnapshotDto(proto));
    }

    @GetMapping(value = "/snapshot", produces = PROTOBUF_MEDIA_TYPE)
    public ResponseEntity<byte[]> getSnapshotProtobuf(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomSnapshotProto proto = telemetryService.getSnapshotForParticipant(roomId, principal.getId());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(PROTOBUF_MEDIA_TYPE))
                .body(proto.toByteArray());
    }

    @GetMapping("/track")
    public ResponseEntity<List<TrackCoordDto>> getTrack(
            @PathVariable Long roomId,
            @RequestParam(required = false) Long userId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(telemetryService.getUserTrack(roomId, principal.getId(), userId));
    }

    @PostMapping("/pause")
    public ResponseEntity<RoomSnapshotDto> pausePersonal(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomSnapshotProto proto = telemetryService.pausePersonal(roomId, principal.getId());
        return ResponseEntity.ok(telemetryService.toSnapshotDto(proto));
    }

    @PostMapping("/resume")
    public ResponseEntity<RoomSnapshotDto> resumePersonal(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomSnapshotProto proto = telemetryService.resumePersonal(roomId, principal.getId());
        return ResponseEntity.ok(telemetryService.toSnapshotDto(proto));
    }

    @PostMapping("/finish-personal")
    public ResponseEntity<RoomSnapshotDto> finishPersonal(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal) {
        RoomSnapshotProto proto = telemetryService.finishPersonal(roomId, principal.getId());
        return ResponseEntity.ok(telemetryService.toSnapshotDto(proto));
    }
}
