package com.syncmate.telemetry;

import com.syncmate.room.Room;
import com.syncmate.user.User;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(
        name = "telemetry_points",
        indexes = {
                @Index(name = "idx_telemetry_room_user_time", columnList = "room_id,user_id,recorded_at")
        }
)
public class TelemetryPoint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "schema_version", nullable = false)
    private int schemaVersion = 1;

    @Column(nullable = false)
    private double lat;

    @Column(nullable = false)
    private double lon;

    @Column(name = "reported_speed_mps")
    private Double reportedSpeedMps;

    @Column(name = "computed_speed_mps", nullable = false)
    private double computedSpeedMps;

    @Column(name = "heart_rate")
    private Integer heartRate;

    @Column(name = "altitude_m")
    private Double altitudeM;

    @Column(name = "steps")
    private Integer steps;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt = Instant.now();

    @Column(name = "break_before", nullable = false, columnDefinition = "boolean default false")
    private boolean breakBefore;

    public boolean isBreakBefore() { return breakBefore; }
    public void setBreakBefore(boolean breakBefore) { this.breakBefore = breakBefore; }

    public TelemetryPoint() {}

    public TelemetryPoint(
            Room room,
            User user,
            int schemaVersion,
            double lat,
            double lon,
            Double reportedSpeedMps,
            double computedSpeedMps,
            Integer heartRate,
            Instant recordedAt
    ) {
        this.room = room;
        this.user = user;
        this.schemaVersion = schemaVersion;
        this.lat = lat;
        this.lon = lon;
        this.reportedSpeedMps = reportedSpeedMps;
        this.computedSpeedMps = computedSpeedMps;
        this.heartRate = heartRate;
        this.recordedAt = recordedAt;
        this.receivedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Room getRoom() { return room; }
    public User getUser() { return user; }
    public int getSchemaVersion() { return schemaVersion; }
    public double getLat() { return lat; }
    public double getLon() { return lon; }
    public Double getReportedSpeedMps() { return reportedSpeedMps; }
    public double getComputedSpeedMps() { return computedSpeedMps; }
    public Integer getHeartRate() { return heartRate; }
    public Double getAltitudeM() { return altitudeM; }
    public void setAltitudeM(Double altitudeM) { this.altitudeM = altitudeM; }
    public Integer getSteps() { return steps; }
    public void setSteps(Integer steps) { this.steps = steps; }
    public Instant getRecordedAt() { return recordedAt; }
    public Instant getReceivedAt() { return receivedAt; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TelemetryPoint that)) return false;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
