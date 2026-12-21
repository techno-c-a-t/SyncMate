package com.syncmate.telemetry;

import com.syncmate.room.Room;
import com.syncmate.user.User;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(
        name = "participant_telemetry_states",
        uniqueConstraints = @UniqueConstraint(columnNames = {"room_id", "user_id"})
)
public class ParticipantTelemetryState {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "total_distance_meters", nullable = false)
    private double totalDistanceMeters = 0.0;

    @Column(name = "last_lat")
    private Double lastLat;

    @Column(name = "last_lon")
    private Double lastLon;

    @Column(name = "last_altitude_m")
    private Double lastAltitudeM;

    @Column(name = "elevation_gain_meters", nullable = false, columnDefinition = "double precision default 0.0")
    private double elevationGainMeters = 0.0;

    @Column(name = "elevation_loss_meters", nullable = false, columnDefinition = "double precision default 0.0")
    private double elevationLossMeters = 0.0;

    @Column(name = "calories_burned", nullable = false, columnDefinition = "double precision default 0.0")
    private double caloriesBurned = 0.0;

    @Column(name = "total_steps", nullable = false, columnDefinition = "integer default 0")
    private int totalSteps = 0;

    @Column(name = "cadence_spm", nullable = false, columnDefinition = "integer default 0")
    private int cadenceSpm = 0;

    @Column(name = "last_speed_mps", nullable = false)
    private double lastSpeedMps = 0.0;

    @Column(name = "avg_speed_mps", nullable = false)
    private double avgSpeedMps = 0.0;

    @Column(name = "last_heart_rate")
    private Integer lastHeartRate;

    @Column(name = "first_point_at")
    private Instant firstPointAt;

    @Column(name = "last_point_at")
    private Instant lastPointAt;

    @Column(name = "accepted_points_count", nullable = false)
    private int acceptedPointsCount = 0;

    @Column(name = "rejected_points_count", nullable = false)
    private int rejectedPointsCount = 0;

    @Column(name = "active_duration_sec", nullable = false)
    private long activeDurationSec = 0L;

    @Column(name = "is_paused", nullable = false, columnDefinition = "boolean default false")
    private boolean paused = false;

    @Column(name = "paused_at")
    private Instant pausedAt;

    @Column(name = "last_resumed_at")
    private Instant lastResumedAt;

    @Column(name = "total_paused_sec", nullable = false, columnDefinition = "bigint default 0")
    private long totalPausedSec = 0L;

    @Column(name = "personal_finished", nullable = false, columnDefinition = "boolean default false")
    private boolean personalFinished = false;

    @Column(name = "personal_finished_at")
    private Instant personalFinishedAt;

    @Column(name = "finish_reason", length = 32)
    private String finishReason = "";

    @Column(name = "weather_temp_c")
    private Float weatherTempC;

    @Column(name = "weather_wind_mps")
    private Float weatherWindMps;

    @Column(name = "weather_code")
    private Integer weatherCode;

    @Column(name = "weather_summary", length = 64)
    private String weatherSummary = "";

    @Column(name = "suspicious_activity", nullable = false, columnDefinition = "boolean default false")
    private boolean suspiciousActivity = false;

    @Column(name = "high_speed_no_steps_streak", nullable = false, columnDefinition = "integer default 0")
    private int highSpeedNoStepsStreak = 0;

    // Keep a single unconfirmed fix across HTTP batches, WS reconnects and restarts.
    @Embedded
    private PendingFix pendingFix;

    @Column(name = "last_upload_id", length = 64)
    private String lastUploadId;

    @Column(name = "last_upload_accepted")
    private Integer lastUploadAccepted;

    String getLastUploadId() { return lastUploadId; }
    int getLastUploadAccepted() { return lastUploadAccepted; }
    void rememberUpload(String id, int accepted) {
        lastUploadId = id;
        lastUploadAccepted = accepted;
    }

    PendingFix getPendingFix() { return pendingFix; }
    void setPendingFix(PendingFix pendingFix) { this.pendingFix = pendingFix; }

    public ParticipantTelemetryState() {}

    public ParticipantTelemetryState(Room room, User user) {
        this.room = room;
        this.user = user;
    }

    public Long getId() { return id; }
    public Room getRoom() { return room; }
    public User getUser() { return user; }
    public double getTotalDistanceMeters() { return totalDistanceMeters; }
    public void setTotalDistanceMeters(double totalDistanceMeters) { this.totalDistanceMeters = totalDistanceMeters; }
    public Double getLastLat() { return lastLat; }
    public void setLastLat(Double lastLat) { this.lastLat = lastLat; }
    public Double getLastLon() { return lastLon; }
    public void setLastLon(Double lastLon) { this.lastLon = lastLon; }
    public Double getLastAltitudeM() { return lastAltitudeM; }
    public void setLastAltitudeM(Double lastAltitudeM) { this.lastAltitudeM = lastAltitudeM; }
    public double getElevationGainMeters() { return elevationGainMeters; }
    public void setElevationGainMeters(double elevationGainMeters) { this.elevationGainMeters = elevationGainMeters; }
    public double getElevationLossMeters() { return elevationLossMeters; }
    public void setElevationLossMeters(double elevationLossMeters) { this.elevationLossMeters = elevationLossMeters; }
    public double getCaloriesBurned() { return caloriesBurned; }
    public void setCaloriesBurned(double caloriesBurned) { this.caloriesBurned = caloriesBurned; }
    public int getTotalSteps() { return totalSteps; }
    public void setTotalSteps(int totalSteps) { this.totalSteps = totalSteps; }
    public int getCadenceSpm() { return cadenceSpm; }
    public void setCadenceSpm(int cadenceSpm) { this.cadenceSpm = cadenceSpm; }
    public double getLastSpeedMps() { return lastSpeedMps; }
    public void setLastSpeedMps(double lastSpeedMps) { this.lastSpeedMps = lastSpeedMps; }
    public double getAvgSpeedMps() { return avgSpeedMps; }
    public void setAvgSpeedMps(double avgSpeedMps) { this.avgSpeedMps = avgSpeedMps; }
    public Integer getLastHeartRate() { return lastHeartRate; }
    public void setLastHeartRate(Integer lastHeartRate) { this.lastHeartRate = lastHeartRate; }
    public Instant getFirstPointAt() { return firstPointAt; }
    public void setFirstPointAt(Instant firstPointAt) { this.firstPointAt = firstPointAt; }
    public Instant getLastPointAt() { return lastPointAt; }
    public void setLastPointAt(Instant lastPointAt) { this.lastPointAt = lastPointAt; }
    public int getAcceptedPointsCount() { return acceptedPointsCount; }
    public void setAcceptedPointsCount(int acceptedPointsCount) { this.acceptedPointsCount = acceptedPointsCount; }
    public int getRejectedPointsCount() { return rejectedPointsCount; }
    public void setRejectedPointsCount(int rejectedPointsCount) { this.rejectedPointsCount = rejectedPointsCount; }
    public long getActiveDurationSec() { return activeDurationSec; }
    public void setActiveDurationSec(long activeDurationSec) { this.activeDurationSec = activeDurationSec; }
    public boolean isPaused() { return paused; }
    public void setPaused(boolean paused) { this.paused = paused; }
    public Instant getPausedAt() { return pausedAt; }
    public void setPausedAt(Instant pausedAt) { this.pausedAt = pausedAt; }
    public Instant getLastResumedAt() { return lastResumedAt; }
    public void setLastResumedAt(Instant lastResumedAt) { this.lastResumedAt = lastResumedAt; }
    public long getTotalPausedSec() { return totalPausedSec; }
    public void setTotalPausedSec(long totalPausedSec) { this.totalPausedSec = totalPausedSec; }
    public boolean isPersonalFinished() { return personalFinished; }
    public void setPersonalFinished(boolean personalFinished) { this.personalFinished = personalFinished; }
    public Instant getPersonalFinishedAt() { return personalFinishedAt; }
    public void setPersonalFinishedAt(Instant personalFinishedAt) { this.personalFinishedAt = personalFinishedAt; }
    public String getFinishReason() { return finishReason != null ? finishReason : ""; }
    public void setFinishReason(String finishReason) { this.finishReason = finishReason != null ? finishReason : ""; }
    public Float getWeatherTempC() { return weatherTempC; }
    public void setWeatherTempC(Float weatherTempC) { this.weatherTempC = weatherTempC; }
    public Float getWeatherWindMps() { return weatherWindMps; }
    public void setWeatherWindMps(Float weatherWindMps) { this.weatherWindMps = weatherWindMps; }
    public Integer getWeatherCode() { return weatherCode; }
    public void setWeatherCode(Integer weatherCode) { this.weatherCode = weatherCode; }
    public String getWeatherSummary() { return weatherSummary != null ? weatherSummary : ""; }
    public void setWeatherSummary(String weatherSummary) { this.weatherSummary = weatherSummary != null ? weatherSummary : ""; }
    public boolean isSuspiciousActivity() { return suspiciousActivity; }
    public void setSuspiciousActivity(boolean suspiciousActivity) { this.suspiciousActivity = suspiciousActivity; }
    public int getHighSpeedNoStepsStreak() { return highSpeedNoStepsStreak; }
    public void setHighSpeedNoStepsStreak(int highSpeedNoStepsStreak) { this.highSpeedNoStepsStreak = highSpeedNoStepsStreak; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ParticipantTelemetryState that)) return false;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
