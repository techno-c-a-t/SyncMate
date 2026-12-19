package com.syncmate.client.theme;

import com.syncmate.telemetry.proto.ParticipantSnapshotProto;
import net.miginfocom.swing.MigLayout;

import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Font;
import java.util.Locale;

/**
 * Participant live telemetry card: header (avatar, name, speed, pace, HR),
 * personal weather & status badges (paused, personal finish, suspicious activity),
 * central TrajectoryCanvas, compact biometric/elevation strip, and footer (distance & gap).
 */
public class ParticipantTelemetryCard extends RoundedPanel {

    private static final Color SELF_BORDER_COLOR = new Color(56, 189, 248, 120);

    private final AvatarBadge avatarBadge;
    private final JLabel nameLabel;
    private final StatusBadge youBadge;
    private final StatusBadge heartRateBadge;
    private final JLabel speedPaceLabel;

    private final JPanel badgesStrip;
    private final JPanel weatherRow;
    private final JPanel statusBadgesRow;
    private final StatusBadge weatherBadge;
    private final StatusBadge pausedBadge;
    private final StatusBadge finishedBadge;
    private final StatusBadge suspiciousBadge;

    private final TrajectoryCanvas trajectoryCanvas;
    private final JLabel metricsStripLabel;

    private final JLabel distanceLabel;
    private final StatusBadge rejectedBadge;
    private final StatusBadge gapBadge;

    public ParticipantTelemetryCard() {
        super(new MigLayout("fillx, insets 14, wrap 1, gapy 8, hidemode 3", "[grow, fill, 0::]", ""),
                ThemeMetrics.RADIUS_CARD,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);

        // Header: Avatar | Name + "Вы" + Speed/Pace | HR badge
        JPanel header = new JPanel(new MigLayout("insets 0, fillx, gap 10", "[][grow, fill, 0::][]", "[center]"));
        header.setOpaque(false);

        avatarBadge = new AvatarBadge(36);

        JPanel identityCol = new JPanel(new MigLayout("insets 0, wrap 1, gapy 2, fillx", "[grow, fill, 0::]", ""));
        identityCol.setOpaque(false);

        JPanel nameRow = new JPanel(new MigLayout("insets 0, gap 6", "[][]", "[center]"));
        nameRow.setOpaque(false);
        nameLabel = UiFactory.bodyLabel("Участник");
        nameLabel.setFont(ThemeTypography.BODY_BOLD);
        youBadge = UiFactory.badge("Вы", StatusBadge.Variant.INFO);
        youBadge.setVisible(false);
        nameRow.add(nameLabel);
        nameRow.add(youBadge, "hidemode 3");

        speedPaceLabel = UiFactory.mutedLabel("0.0 км/ч  •  — мин/км");
        speedPaceLabel.setFont(ThemeTypography.CAPTION);

        identityCol.add(nameRow, "growx");
        identityCol.add(speedPaceLabel, "growx");

        heartRateBadge = UiFactory.badge("♥ —", StatusBadge.Variant.DANGER);
        heartRateBadge.setVisible(false);

        header.add(avatarBadge);
        header.add(identityCol, "growx");
        header.add(heartRateBadge, "hidemode 3");
        add(header, "growx");

        // Weather & Status Badges Strip (2 rows with hidemode 3 to prevent horizontal overflow on narrow windows)
        badgesStrip = new JPanel(new MigLayout("insets 0, wrap 1, gapy 4, fillx, hidemode 3", "[grow, fill, 0::]", ""));
        badgesStrip.setOpaque(false);

        weatherRow = new JPanel(new MigLayout("insets 0, gap 6, hidemode 3", "[0::]", "[center]"));
        weatherRow.setOpaque(false);
        weatherBadge = UiFactory.badge("", StatusBadge.Variant.INFO);
        weatherBadge.setVisible(false);
        weatherRow.add(weatherBadge, "hidemode 3");
        weatherRow.setVisible(false);

        statusBadgesRow = new JPanel(new MigLayout("insets 0, gap 4, hidemode 3", "[0::][0::][0::]", "[center]"));
        statusBadgesRow.setOpaque(false);

        pausedBadge = UiFactory.badge("На паузе", StatusBadge.Variant.WARNING);
        pausedBadge.setToolTipText("Участник поставил личную тренировку на паузу");
        pausedBadge.setVisible(false);

        finishedBadge = UiFactory.badge("Финиш 00:00", StatusBadge.Variant.SUCCESS);
        finishedBadge.setVisible(false);

        suspiciousBadge = UiFactory.badge("Подозр.", StatusBadge.Variant.DANGER);
        suspiciousBadge.setToolTipText("Обнаружена подозрительная активность по телеметрии");
        suspiciousBadge.setVisible(false);

        statusBadgesRow.add(pausedBadge, "hidemode 3");
        statusBadgesRow.add(finishedBadge, "hidemode 3");
        statusBadgesRow.add(suspiciousBadge, "hidemode 3");
        statusBadgesRow.setVisible(false);

        badgesStrip.add(weatherRow, "growx, wmin 0, hidemode 3");
        badgesStrip.add(statusBadgesRow, "growx, wmin 0, hidemode 3");
        badgesStrip.setVisible(false);
        add(badgesStrip, "growx, wmin 0, hidemode 3");

        // Center: Large Trajectory Canvas
        trajectoryCanvas = new TrajectoryCanvas();
        add(trajectoryCanvas, "growx, h 155!, hidemode 3");

        // Compact Biometrics & Elevation Metrics Strip
        metricsStripLabel = UiFactory.mutedLabel("↗ +0м ↘ -0м  •  0 ккал  •  0 ш");
        metricsStripLabel.setFont(ThemeTypography.CAPTION);
        metricsStripLabel.setForeground(ThemePalette.TEXT_SECONDARY);
        add(metricsStripLabel, "growx, hidemode 3");

        // Footer: Distance on left | Rejected badge + Gap badge on right
        JPanel footer = new JPanel(new MigLayout("insets 0, fillx, gap 8", "[grow, fill, 0::][]", "[center]"));
        footer.setOpaque(false);

        distanceLabel = UiFactory.bodyLabel("0.00 км");
        distanceLabel.setFont(ThemeTypography.H2.deriveFont(Font.BOLD, 15f));
        distanceLabel.setForeground(ThemePalette.TEXT_PRIMARY);

        JPanel badgesRight = new JPanel(new MigLayout("insets 0, gap 6", "[][]", "[center]"));
        badgesRight.setOpaque(false);

        rejectedBadge = UiFactory.badge("", StatusBadge.Variant.WARNING);
        rejectedBadge.setVisible(false);

        gapBadge = UiFactory.badge("Наравне", StatusBadge.Variant.NEUTRAL);

        badgesRight.add(rejectedBadge, "hidemode 3");
        badgesRight.add(gapBadge);

        footer.add(distanceLabel, "growx");
        footer.add(badgesRight, "align right");
        add(footer, "growx");
    }

    public void update(
            ParticipantSnapshotProto snapshot,
            boolean isCurrentUser,
            double interpolatedDistanceMeters,
            double gapFromCurrentUserMeters,
            Double interpLat,
            Double interpLon
    ) {
        update(snapshot, isCurrentUser, interpolatedDistanceMeters, gapFromCurrentUserMeters, interpLat, interpLon, true);
    }

    public void update(
            ParticipantSnapshotProto snapshot,
            boolean isCurrentUser,
            double interpolatedDistanceMeters,
            double gapFromCurrentUserMeters,
            Double interpLat,
            Double interpLon,
            boolean betaMode
    ) {
        if (snapshot == null) {
            return;
        }

        String effectiveName = !snapshot.getDisplayName().isBlank()
                ? snapshot.getDisplayName()
                : (!snapshot.getUsername().isBlank() ? snapshot.getUsername() : "Участник #" + snapshot.getUserId());

        avatarBadge.setUsername(effectiveName);
        avatarBadge.setAccentColor(snapshot.getAvatarColor());
        nameLabel.setText(effectiveName);
        youBadge.setVisible(isCurrentUser);
        setBorderColor(isCurrentUser ? SELF_BORDER_COLOR : ThemePalette.BORDER);

        boolean desktopObserverOnly = !betaMode
                && isCurrentUser
                && !snapshot.getHasPosition()
                && snapshot.getTotalSteps() == 0
                && interpolatedDistanceMeters < 1.0;

        if (desktopObserverOnly) {
            speedPaceLabel.setText("Режим наблюдателя (ПК)");
            heartRateBadge.setVisible(false);
            badgesStrip.setVisible(false);
            trajectoryCanvas.setVisible(false);
            metricsStripLabel.setVisible(false);
            distanceLabel.setVisible(false);
            rejectedBadge.setVisible(false);
            updateBadgeIfChanged(gapBadge, "Наблюдатель", StatusBadge.Variant.INFO, true);
            revalidate();
            repaint();
            return;
        }

        if (!trajectoryCanvas.isVisible()) {
            trajectoryCanvas.setVisible(true);
            metricsStripLabel.setVisible(true);
            distanceLabel.setVisible(true);
        }

        float speedMps = Math.max(0f, snapshot.getCurrentSpeedMps());
        double speedKmh = speedMps * 3.6;
        String paceText = formatPace(speedMps);
        speedPaceLabel.setText(String.format(Locale.US, "%.1f км/ч  •  %s", speedKmh, paceText));

        if (betaMode && snapshot.hasLastHeartRate() && snapshot.getLastHeartRate() > 0) {
            updateBadgeIfChanged(heartRateBadge, "♥ " + snapshot.getLastHeartRate(), StatusBadge.Variant.DANGER, true);
        } else {
            heartRateBadge.setVisible(false);
        }

        // Personal weather badge
        boolean showWeather = snapshot.hasWeatherTempC();
        if (showWeather) {
            String weatherText = formatWeather(snapshot);
            updateBadgeIfChanged(weatherBadge, weatherText, StatusBadge.Variant.INFO, true);
            weatherBadge.setToolTipText("Персональная погода в локации участника: " + weatherText);
        } else {
            weatherBadge.setVisible(false);
        }

        // Status badges: paused / personal finished / suspicious activity
        boolean showPaused = snapshot.getIsPaused();
        pausedBadge.setVisible(showPaused);

        boolean showFinished = snapshot.getPersonalFinished();
        if (showFinished) {
            String finishText = formatPersonalFinish(snapshot);
            updateBadgeIfChanged(finishedBadge, finishText, StatusBadge.Variant.SUCCESS, true);
            String localizedReason = formatFinishReason(snapshot.getFinishReason());
            finishedBadge.setToolTipText(localizedReason != null
                    ? "Личный финиш (" + localizedReason + ")"
                    : "Участник завершил свой забег");
        } else {
            finishedBadge.setVisible(false);
        }

        boolean showSuspicious = snapshot.getSuspiciousActivity();
        suspiciousBadge.setVisible(showSuspicious);

        boolean anyStatusBadge = showPaused || showFinished || showSuspicious;
        boolean anyMetaBadge = showWeather || anyStatusBadge;
        boolean layoutChanged = false;
        if (weatherRow.isVisible() != showWeather) {
            weatherRow.setVisible(showWeather);
            layoutChanged = true;
        }
        if (statusBadgesRow.isVisible() != anyStatusBadge) {
            statusBadgesRow.setVisible(anyStatusBadge);
            layoutChanged = true;
        }
        if (badgesStrip.isVisible() != anyMetaBadge) {
            badgesStrip.setVisible(anyMetaBadge);
            layoutChanged = true;
        }
        if (layoutChanged) {
            badgesStrip.revalidate();
            revalidate();
        }

        // Compact elevation + calories + steps/cadence strip
        String metricsText = formatMetricsStrip(snapshot);
        metricsStripLabel.setText(metricsText);
        metricsStripLabel.setToolTipText(metricsText);

        // Footer distance + rejected + gap
        double safeDist = Math.max(0.0, interpolatedDistanceMeters);
        distanceLabel.setText(String.format(Locale.US, "%.2f км", safeDist / 1000.0));

        int rejected = snapshot.getRejectedPoints();
        if (rejected > 0) {
            updateBadgeIfChanged(rejectedBadge, "Откл: " + rejected, StatusBadge.Variant.WARNING, true);
            rejectedBadge.setToolTipText("Отклонено анти-читом точек: " + rejected);
        } else {
            rejectedBadge.setVisible(false);
        }

        if (isCurrentUser) {
            updateBadgeIfChanged(gapBadge, "Ваша позиция", StatusBadge.Variant.INFO, true);
        } else if (Math.abs(gapFromCurrentUserMeters) < 1.0) {
            updateBadgeIfChanged(gapBadge, "Наравне", StatusBadge.Variant.NEUTRAL, true);
        } else if (gapFromCurrentUserMeters > 0) {
            updateBadgeIfChanged(gapBadge, "+" + formatGapDistance(gapFromCurrentUserMeters) + " впереди", StatusBadge.Variant.WARNING, true);
        } else {
            updateBadgeIfChanged(gapBadge, "−" + formatGapDistance(-gapFromCurrentUserMeters) + " позади", StatusBadge.Variant.SUCCESS, true);
        }

        Double lat = interpLat != null ? interpLat : (snapshot.getHasPosition() ? snapshot.getLastLat() : null);
        Double lon = interpLon != null ? interpLon : (snapshot.getHasPosition() ? snapshot.getLastLon() : null);
        trajectoryCanvas.setTrack(snapshot.getTrackList(), lat, lon, snapshot.getAvatarColor());
    }

    private static void updateBadgeIfChanged(StatusBadge badge, String text, StatusBadge.Variant variant, boolean visible) {
        Object prevVariant = badge.getClientProperty("syncmate.badge.variant");
        if (!text.equals(badge.getText()) || prevVariant != variant) {
            badge.putClientProperty("syncmate.badge.variant", variant);
            badge.setBadge(text, variant);
        }
        if (badge.isVisible() != visible) {
            badge.setVisible(visible);
        }
    }

    public static String formatWeather(ParticipantSnapshotProto snapshot) {
        StringBuilder sb = new StringBuilder();
        int roundedTemp = Math.round(snapshot.getWeatherTempC());
        if (roundedTemp > 0) {
            sb.append('+').append(roundedTemp).append("°C");
        } else {
            sb.append(roundedTemp).append("°C");
        }
        if (snapshot.hasWeatherWindMps() && Float.isFinite(snapshot.getWeatherWindMps())) {
            sb.append(" • ").append(String.format(Locale.US, "%.1f м/с", Math.max(0f, snapshot.getWeatherWindMps())));
        }
        String summary = snapshot.getWeatherSummary();
        if (summary != null && !summary.isBlank()) {
            sb.append(" • ").append(summary.trim());
        }
        return sb.toString();
    }

    public static String formatMetricsStrip(ParticipantSnapshotProto snapshot) {
        long gain = Math.round(Math.max(0.0, snapshot.getElevationGainMeters()));
        long loss = Math.round(Math.max(0.0, snapshot.getElevationLossMeters()));
        long kcal = Math.round(Math.max(0.0, snapshot.getCaloriesBurned()));
        int steps = Math.max(0, snapshot.getTotalSteps());
        int cadence = Math.max(0, snapshot.getCadenceSpm());

        String stepsPart = cadence > 0
                ? String.format(Locale.US, "%d ш (%d/мин)", steps, cadence)
                : String.format(Locale.US, "%d ш", steps);

        return String.format(Locale.US, "↗ +%dм ↘ -%dм  •  %d ккал  •  %s", gain, loss, kcal, stepsPart);
    }

    public static String formatPersonalFinish(ParticipantSnapshotProto snapshot) {
        String duration = formatDuration(Math.max(0L, snapshot.getActiveDurationSec()));
        String reason = snapshot.getFinishReason();
        boolean byGoal = reason != null && reason.toUpperCase(Locale.ROOT).contains("GOAL");
        return byGoal ? ("Финиш " + duration + " (Цель!)") : ("Финиш " + duration);
    }

    public static String formatFinishReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        return switch (reason.trim().toUpperCase(Locale.ROOT)) {
            case "GOAL_REACHED" -> "Цель достигнута";
            case "MANUAL_FINISH" -> "Досрочный финиш";
            default -> reason.trim();
        };
    }

    public static String formatDuration(long totalSeconds) {
        long safe = Math.max(0L, totalSeconds);
        long hours = safe / 3600L;
        long mins = (safe % 3600L) / 60L;
        long secs = safe % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    private static String formatPace(float speedMps) {
        if (speedMps < 0.25f) {
            return "— мин/км";
        }
        double secPerKm = 1000.0 / speedMps;
        if (secPerKm > 3599.0) {
            return "— мин/км";
        }
        int totalSec = (int) Math.round(secPerKm);
        int mins = totalSec / 60;
        int secs = totalSec % 60;
        return String.format(Locale.US, "%d:%02d мин/км", mins, secs);
    }

    private static String formatGapDistance(double meters) {
        if (meters >= 1000.0) {
            return String.format(Locale.US, "%.2f км", meters / 1000.0);
        }
        return String.format(Locale.US, "%.0f м", meters);
    }
}
