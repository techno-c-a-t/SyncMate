package com.syncmate.room;

/**
 * Supported workout activity types with physics, calorie, and anti-cheat parameters.
 */
public enum ActivityType {
    RUNNING("Бег", 12.5, 150.0, true, 4.0, 1.036, 0.00045),
    WALKING("Ходьба", 4.2, 80.0, true, 2.8, 0.72, 0.00035),
    CYCLING("Вело", 25.0, 300.0, false, Double.POSITIVE_INFINITY, 0.42, 0.0);

    private final String displayName;
    private final double maxSpeedMps;
    private final double maxSingleJumpMeters;
    private final boolean usesSteps;
    private final double noStepsSpeedThresholdMps;
    private final double flatKcalPerKgPerKm;
    private final double stepKcalPerKg;

    ActivityType(
            String displayName,
            double maxSpeedMps,
            double maxSingleJumpMeters,
            boolean usesSteps,
            double noStepsSpeedThresholdMps,
            double flatKcalPerKgPerKm,
            double stepKcalPerKg
    ) {
        this.displayName = displayName;
        this.maxSpeedMps = maxSpeedMps;
        this.maxSingleJumpMeters = maxSingleJumpMeters;
        this.usesSteps = usesSteps;
        this.noStepsSpeedThresholdMps = noStepsSpeedThresholdMps;
        this.flatKcalPerKgPerKm = flatKcalPerKgPerKm;
        this.stepKcalPerKg = stepKcalPerKg;
    }

    public String getDisplayName() { return displayName; }
    public double getMaxSpeedMps() { return maxSpeedMps; }
    public double getMaxSingleJumpMeters() { return maxSingleJumpMeters; }
    public boolean usesSteps() { return usesSteps; }
    public double getNoStepsSpeedThresholdMps() { return noStepsSpeedThresholdMps; }
    public double getFlatKcalPerKgPerKm() { return flatKcalPerKgPerKm; }
    public double getStepKcalPerKg() { return stepKcalPerKg; }

    public static ActivityType parseOrDefault(String raw) {
        if (raw == null || raw.isBlank()) {
            return RUNNING;
        }
        return ActivityType.valueOf(raw.trim().toUpperCase());
    }
}
