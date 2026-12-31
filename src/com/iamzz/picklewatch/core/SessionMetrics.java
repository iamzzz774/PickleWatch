package com.iamzz.picklewatch.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SessionMetrics {
    public static final long RALLY_GAP_MS = 5_500L;
    public static final double PICKLEBALL_MET = 6.0;
    public static final int MIN_WEIGHT_KG = 40;
    public static final int MAX_WEIGHT_KG = 150;
    public static final int DEFAULT_WEIGHT_KG = 70;
    public static final double ESTIMATED_RACKET_RADIUS_M = 0.75;
    public static final double LINEAR_ACCEL_IMPULSE_SECONDS = 0.15;
    public static final double BALL_EXIT_SPEED_MULTIPLIER = 1.40;
    public static final double MAX_ESTIMATED_SPEED_KMH = 160.0;
    public static final double MAX_INTENSITY = 100.0;
    public static final int MAX_SWING_EVENTS = 512;

    /** One immutable, compact event on the pause-excluding session timeline. */
    public static final class SwingEvent {
        public final long activeOffsetMs;
        public final String classification;
        public final double intensity;
        public final double estimatedSpeedKmh;
        public final int rallyNumber;

        public SwingEvent(
                long activeOffsetMs,
                String classification,
                double intensity,
                double estimatedSpeedKmh,
                int rallyNumber) {
            this.activeOffsetMs = Math.max(0L, activeOffsetMs);
            this.classification = sanitizeClassification(classification);
            this.intensity = finiteInRange(intensity, 0.0, MAX_INTENSITY);
            this.estimatedSpeedKmh = finiteInRange(
                    estimatedSpeedKmh, 0.0, MAX_ESTIMATED_SPEED_KMH);
            this.rallyNumber = Math.max(1, rallyNumber);
        }
    }

    public static final class Snapshot {
        public final long activeDurationMs;
        public final int swingCount;
        public final int forehandCount;
        public final int backhandCount;
        public final int serveCount;
        public final int otherCount;
        public final double intensityTotal;
        public final double maxIntensity;
        public final int currentHeartRate;
        public final long heartRateTotal;
        public final int heartRateSamples;
        public final int maxHeartRate;
        public final int myScore;
        public final int opponentScore;
        public final int rallyCount;
        public final int currentRallySwingCount;
        public final int longestRallySwingCount;
        public final long lastSwingElapsedRealtimeMs;
        public final int bodyWeightKg;
        public final double estimatedSpeedTotalKmh;
        public final double maxEstimatedSpeedKmh;
        public final List<SwingEvent> swingEvents;
        public final boolean swingEventsTruncated;

        public Snapshot(
                long activeDurationMs,
                int swingCount,
                int forehandCount,
                int backhandCount,
                int serveCount,
                int otherCount,
                double intensityTotal,
                double maxIntensity,
                int currentHeartRate,
                long heartRateTotal,
                int heartRateSamples,
                int maxHeartRate,
                int myScore,
                int opponentScore) {
            this(
                    activeDurationMs,
                    swingCount,
                    forehandCount,
                    backhandCount,
                    serveCount,
                    otherCount,
                    intensityTotal,
                    maxIntensity,
                    currentHeartRate,
                    heartRateTotal,
                    heartRateSamples,
                    maxHeartRate,
                    myScore,
                    opponentScore,
                    0,
                    0,
                    0,
                    -1L,
                    DEFAULT_WEIGHT_KG,
                    0.0,
                    0.0);
        }

        public Snapshot(
                long activeDurationMs,
                int swingCount,
                int forehandCount,
                int backhandCount,
                int serveCount,
                int otherCount,
                double intensityTotal,
                double maxIntensity,
                int currentHeartRate,
                long heartRateTotal,
                int heartRateSamples,
                int maxHeartRate,
                int myScore,
                int opponentScore,
                int rallyCount,
                int currentRallySwingCount,
                int longestRallySwingCount,
                long lastSwingElapsedRealtimeMs,
                int bodyWeightKg,
                double estimatedSpeedTotalKmh,
                double maxEstimatedSpeedKmh) {
            this(
                    activeDurationMs,
                    swingCount,
                    forehandCount,
                    backhandCount,
                    serveCount,
                    otherCount,
                    intensityTotal,
                    maxIntensity,
                    currentHeartRate,
                    heartRateTotal,
                    heartRateSamples,
                    maxHeartRate,
                    myScore,
                    opponentScore,
                    rallyCount,
                    currentRallySwingCount,
                    longestRallySwingCount,
                    lastSwingElapsedRealtimeMs,
                    bodyWeightKg,
                    estimatedSpeedTotalKmh,
                    maxEstimatedSpeedKmh,
                    Collections.<SwingEvent>emptyList(),
                    false);
        }

        public Snapshot(
                long activeDurationMs,
                int swingCount,
                int forehandCount,
                int backhandCount,
                int serveCount,
                int otherCount,
                double intensityTotal,
                double maxIntensity,
                int currentHeartRate,
                long heartRateTotal,
                int heartRateSamples,
                int maxHeartRate,
                int myScore,
                int opponentScore,
                int rallyCount,
                int currentRallySwingCount,
                int longestRallySwingCount,
                long lastSwingElapsedRealtimeMs,
                int bodyWeightKg,
                double estimatedSpeedTotalKmh,
                double maxEstimatedSpeedKmh,
                List<SwingEvent> swingEvents,
                boolean swingEventsTruncated) {
            this.activeDurationMs = Math.max(0L, activeDurationMs);
            this.swingCount = Math.max(0, swingCount);
            this.forehandCount = Math.max(0, forehandCount);
            this.backhandCount = Math.max(0, backhandCount);
            this.serveCount = Math.max(0, serveCount);
            this.otherCount = Math.max(0, otherCount);
            this.intensityTotal = finiteNonNegative(intensityTotal);
            this.maxIntensity = finiteNonNegative(maxIntensity);
            this.currentHeartRate = Math.max(0, currentHeartRate);
            this.heartRateTotal = Math.max(0, heartRateTotal);
            this.heartRateSamples = Math.max(0, heartRateSamples);
            this.maxHeartRate = Math.max(0, maxHeartRate);
            this.myScore = Math.max(0, myScore);
            this.opponentScore = Math.max(0, opponentScore);
            if (this.swingCount == 0) {
                this.rallyCount = 0;
                this.currentRallySwingCount = 0;
                this.longestRallySwingCount = 0;
                this.lastSwingElapsedRealtimeMs = -1L;
            } else if (rallyCount <= 0) {
                // Backward-compatible restore for snapshots created before rally tracking.
                this.rallyCount = 1;
                this.currentRallySwingCount = this.swingCount;
                this.longestRallySwingCount = this.swingCount;
                this.lastSwingElapsedRealtimeMs =
                        validElapsedRealtime(lastSwingElapsedRealtimeMs)
                                ? lastSwingElapsedRealtimeMs : -1L;
            } else {
                this.rallyCount = Math.min(this.swingCount, Math.max(1, rallyCount));
                this.currentRallySwingCount = Math.min(
                        this.swingCount, Math.max(1, currentRallySwingCount));
                this.longestRallySwingCount = Math.min(
                        this.swingCount,
                        Math.max(this.currentRallySwingCount, longestRallySwingCount));
                this.lastSwingElapsedRealtimeMs =
                        validElapsedRealtime(lastSwingElapsedRealtimeMs)
                                ? lastSwingElapsedRealtimeMs : -1L;
            }
            this.bodyWeightKg = sanitizeWeightKg(bodyWeightKg);
            this.estimatedSpeedTotalKmh = finiteInRange(
                    estimatedSpeedTotalKmh, 0.0,
                    this.swingCount * MAX_ESTIMATED_SPEED_KMH);
            this.maxEstimatedSpeedKmh = finiteInRange(
                    maxEstimatedSpeedKmh, 0.0, MAX_ESTIMATED_SPEED_KMH);
            List<SwingEvent> source = swingEvents == null
                    ? Collections.<SwingEvent>emptyList() : swingEvents;
            int eventCount = Math.min(MAX_SWING_EVENTS, source.size());
            ArrayList<SwingEvent> copy = new ArrayList<SwingEvent>(eventCount);
            for (int index = 0; index < eventCount; index++) {
                SwingEvent event = source.get(index);
                if (event != null) copy.add(event);
            }
            this.swingEvents = Collections.unmodifiableList(copy);
            this.swingEventsTruncated = swingEventsTruncated
                    || source.size() > MAX_SWING_EVENTS;
        }
    }

    private long accumulatedActiveMs;
    private long activeSegmentStartMs;
    private boolean running;
    private boolean finished;
    private int swingCount;
    private int forehandCount;
    private int backhandCount;
    private int serveCount;
    private int otherCount;
    private double intensityTotal;
    private double maxIntensity;
    private double estimatedSpeedTotalKmh;
    private double maxEstimatedSpeedKmh;
    private int currentHeartRate;
    private long heartRateTotal;
    private int heartRateSamples;
    private int maxHeartRate;
    private int pendingHeartRate;
    private int myScore;
    private int opponentScore;
    private int rallyCount;
    private int currentRallySwingCount;
    private int longestRallySwingCount;
    private long lastSwingElapsedRealtimeMs = -1L;
    private boolean pendingNewRallyFromScore;
    private final int bodyWeightKg;
    private final ArrayList<SwingEvent> swingEvents = new ArrayList<SwingEvent>();
    private boolean swingEventsTruncated;

    public SessionMetrics() {
        this(DEFAULT_WEIGHT_KG);
    }

    public SessionMetrics(int bodyWeightKg) {
        this.bodyWeightKg = sanitizeWeightKg(bodyWeightKg);
    }

    public void start(long nowMs) {
        if (running || finished) {
            return;
        }
        running = true;
        activeSegmentStartMs = nowMs;
    }

    public void pause(long nowMs) {
        if (!running) {
            return;
        }
        accumulatedActiveMs += Math.max(0L, nowMs - activeSegmentStartMs);
        running = false;
    }

    public void resume(long nowMs) {
        if (running || finished) {
            return;
        }
        running = true;
        activeSegmentStartMs = nowMs;
    }

    public void finish(long nowMs) {
        pause(nowMs);
        finished = true;
    }

    public void addSwing(SwingDetector.SwingClass swingClass, double intensity) {
        addSwing(swingClass, intensity, -1L);
    }

    public void addSwing(
            SwingDetector.SwingClass swingClass,
            double intensity,
            long elapsedRealtimeMs) {
        addSwing(swingClass, intensity, elapsedRealtimeMs, 0.0);
    }

    public void addSwing(
            SwingDetector.SwingClass swingClass,
            double intensity,
            long elapsedRealtimeMs,
            double estimatedSpeedKmh) {
        if (swingClass == null) {
            swingClass = SwingDetector.SwingClass.OTHER;
        }
        updateRally(elapsedRealtimeMs);
        swingCount++;
        switch (swingClass) {
            case FOREHAND:
                forehandCount++;
                break;
            case BACKHAND:
                backhandCount++;
                break;
            case SERVE: // Legacy detector/snapshot compatibility only.
            case OTHER:
            default:
                otherCount++;
                break;
        }
        double safeIntensity = finiteNonNegative(intensity);
        safeIntensity = Math.min(MAX_INTENSITY, safeIntensity);
        intensityTotal += safeIntensity;
        maxIntensity = Math.max(maxIntensity, safeIntensity);
        double safeSpeed = finiteInRange(
                estimatedSpeedKmh, 0.0, MAX_ESTIMATED_SPEED_KMH);
        estimatedSpeedTotalKmh += safeSpeed;
        maxEstimatedSpeedKmh = Math.max(maxEstimatedSpeedKmh, safeSpeed);
        recordSwingEvent(
                swingClass, safeIntensity, elapsedRealtimeMs, safeSpeed, rallyCount);
    }

    private void recordSwingEvent(
            SwingDetector.SwingClass swingClass,
            double intensity,
            long elapsedRealtimeMs,
            double estimatedSpeedKmh,
            int rallyNumber) {
        if (swingEvents.size() >= MAX_SWING_EVENTS) {
            swingEventsTruncated = true;
            return;
        }
        long activeOffsetMs = elapsedRealtimeMs < 0L
                ? accumulatedActiveMs : getActiveDurationMs(elapsedRealtimeMs);
        if (!swingEvents.isEmpty()) {
            activeOffsetMs = Math.max(
                    activeOffsetMs,
                    swingEvents.get(swingEvents.size() - 1).activeOffsetMs);
        }
        swingEvents.add(new SwingEvent(
                activeOffsetMs, classificationName(swingClass), intensity,
                estimatedSpeedKmh, rallyNumber));
    }

    private void updateRally(long elapsedRealtimeMs) {
        boolean validTimestamp = validElapsedRealtime(elapsedRealtimeMs);
        boolean startsNewRally = rallyCount == 0
                || currentRallySwingCount == 0
                || pendingNewRallyFromScore;
        if (!startsNewRally
                && validTimestamp
                && lastSwingElapsedRealtimeMs >= 0L
                && elapsedRealtimeMs >= lastSwingElapsedRealtimeMs
                && elapsedRealtimeMs - lastSwingElapsedRealtimeMs > RALLY_GAP_MS) {
            startsNewRally = true;
        }
        pendingNewRallyFromScore = false;

        if (startsNewRally) {
            rallyCount++;
            currentRallySwingCount = 1;
        } else {
            currentRallySwingCount++;
        }
        longestRallySwingCount =
                Math.max(longestRallySwingCount, currentRallySwingCount);

        if (validTimestamp) {
            // A clock reset/restore must not create a false rally. Adopting the lower
            // non-monotonic value gives subsequent valid samples a safe new baseline.
            lastSwingElapsedRealtimeMs = elapsedRealtimeMs;
        }
    }

    public void addHeartRate(int heartRate) {
        if (heartRate < 50 || heartRate > 220) {
            return;
        }
        if (currentHeartRate > 0 && Math.abs(heartRate - currentHeartRate) > 35) {
            if (pendingHeartRate == 0 || Math.abs(heartRate - pendingHeartRate) > 8) {
                pendingHeartRate = heartRate;
                return;
            }
        }
        pendingHeartRate = 0;
        currentHeartRate = heartRate;
        heartRateTotal += heartRate;
        heartRateSamples++;
        maxHeartRate = Math.max(maxHeartRate, heartRate);
    }

    public void incrementMyScore() {
        myScore++;
        if (currentRallySwingCount > 0) {
            pendingNewRallyFromScore = true;
        }
    }

    public void decrementMyScore() {
        myScore = Math.max(0, myScore - 1);
    }

    public void incrementOpponentScore() {
        opponentScore++;
        if (currentRallySwingCount > 0) {
            pendingNewRallyFromScore = true;
        }
    }

    public void decrementOpponentScore() {
        opponentScore = Math.max(0, opponentScore - 1);
    }

    public long getActiveDurationMs(long nowMs) {
        if (!running) {
            return accumulatedActiveMs;
        }
        return accumulatedActiveMs + Math.max(0L, nowMs - activeSegmentStartMs);
    }

    public double getCadencePerMinute(long nowMs) {
        long duration = getActiveDurationMs(nowMs);
        if (duration <= 0L) {
            return 0.0;
        }
        return swingCount * 60_000.0 / duration;
    }

    public double getAverageIntensity() {
        return swingCount == 0 ? 0.0 : intensityTotal / swingCount;
    }

    public double getMaxIntensity() {
        return maxIntensity;
    }

    public double getAverageEstimatedSpeedKmh() {
        return swingCount == 0 ? 0.0 : estimatedSpeedTotalKmh / swingCount;
    }

    public double getMaxEstimatedSpeedKmh() {
        return maxEstimatedSpeedKmh;
    }

    public int getSwingCount() {
        return swingCount;
    }

    public int getForehandCount() {
        return forehandCount;
    }

    public int getBackhandCount() {
        return backhandCount;
    }

    public int getServeCount() {
        return serveCount;
    }

    public int getOtherCount() {
        return otherCount;
    }

    public int getCurrentHeartRate() {
        return currentHeartRate;
    }

    public int getAverageHeartRate() {
        return heartRateSamples == 0 ? 0
                : (int) Math.round(heartRateTotal / (double) heartRateSamples);
    }

    public int getMaxHeartRate() {
        return maxHeartRate;
    }

    public int getMyScore() {
        return myScore;
    }

    public int getOpponentScore() {
        return opponentScore;
    }

    public int getRallyCount() {
        return rallyCount;
    }

    public int getCurrentRallySwingCount() {
        return currentRallySwingCount;
    }

    public int getLongestRallySwingCount() {
        return longestRallySwingCount;
    }

    public int getBodyWeightKg() {
        return bodyWeightKg;
    }

    public double getEstimatedCalories(long nowMs) {
        return estimateCalories(getActiveDurationMs(nowMs), bodyWeightKg);
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isFinished() {
        return finished;
    }

    public Snapshot snapshot(long nowMs) {
        return new Snapshot(
                getActiveDurationMs(nowMs),
                swingCount,
                forehandCount,
                backhandCount,
                serveCount,
                otherCount,
                intensityTotal,
                maxIntensity,
                currentHeartRate,
                heartRateTotal,
                heartRateSamples,
                maxHeartRate,
                myScore,
                opponentScore,
                rallyCount,
                currentRallySwingCount,
                longestRallySwingCount,
                lastSwingElapsedRealtimeMs,
                bodyWeightKg,
                estimatedSpeedTotalKmh,
                maxEstimatedSpeedKmh,
                swingEvents,
                swingEventsTruncated);
    }

    public static SessionMetrics fromSnapshot(Snapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot == null");
        }
        SessionMetrics metrics = new SessionMetrics(snapshot.bodyWeightKg);
        metrics.accumulatedActiveMs = snapshot.activeDurationMs;
        metrics.swingCount = snapshot.swingCount;
        metrics.forehandCount = snapshot.forehandCount;
        metrics.backhandCount = snapshot.backhandCount;
        metrics.serveCount = snapshot.serveCount;
        metrics.otherCount = snapshot.otherCount;
        metrics.intensityTotal = snapshot.intensityTotal;
        metrics.maxIntensity = snapshot.maxIntensity;
        metrics.estimatedSpeedTotalKmh = snapshot.estimatedSpeedTotalKmh;
        metrics.maxEstimatedSpeedKmh = snapshot.maxEstimatedSpeedKmh;
        metrics.currentHeartRate = snapshot.currentHeartRate;
        metrics.heartRateTotal = snapshot.heartRateTotal;
        metrics.heartRateSamples = snapshot.heartRateSamples;
        metrics.maxHeartRate = snapshot.maxHeartRate;
        metrics.myScore = snapshot.myScore;
        metrics.opponentScore = snapshot.opponentScore;
        metrics.rallyCount = snapshot.rallyCount;
        metrics.currentRallySwingCount = snapshot.currentRallySwingCount;
        metrics.longestRallySwingCount = snapshot.longestRallySwingCount;
        metrics.lastSwingElapsedRealtimeMs = snapshot.lastSwingElapsedRealtimeMs;
        metrics.swingEvents.addAll(snapshot.swingEvents);
        metrics.swingEventsTruncated = snapshot.swingEventsTruncated;
        return metrics;
    }

    /**
     * Estimated energy only: MET × 3.5 × kg ÷ 200 × active minutes.
     * The fixed 6.0 MET assumption is not a medical measurement.
     */
    public static double estimateCalories(long activeDurationMs, int bodyWeightKg) {
        double activeMinutes = Math.max(0L, activeDurationMs) / 60_000.0;
        return PICKLEBALL_MET * 3.5 * sanitizeWeightKg(bodyWeightKg)
                / 200.0 * activeMinutes;
    }

    /**
     * Heuristic racket-head speed from wrist angular velocity. The effective radius
     * combines forearm and paddle leverage and is not a calibrated radar reading.
     */
    public static double estimateRacketHeadSpeedKmh(double wristAngularRateRadPerSecond) {
        double safeRate = finiteNonNegative(wristAngularRateRadPerSecond);
        return finiteInRange(
                safeRate * ESTIMATED_RACKET_RADIUS_M * 3.6,
                0.0, MAX_ESTIMATED_SPEED_KMH);
    }

    /**
     * Heuristic ball exit speed combining wrist rotational leverage and linear
     * acceleration impulse, scaled by USA Pickleball PBCoR (~0.40) collision factor.
     * Not a calibrated radar measurement.
     */
    public static double estimateBallSpeedKmh(
            double wristAngularRateRadPerSecond,
            double peakLinearAccelerationMps2) {
        double safeRate = finiteNonNegative(wristAngularRateRadPerSecond);
        double safeAccel = finiteNonNegative(peakLinearAccelerationMps2);
        double paddleSpeedMps = safeRate * ESTIMATED_RACKET_RADIUS_M
                + safeAccel * LINEAR_ACCEL_IMPULSE_SECONDS;
        return finiteInRange(
                paddleSpeedMps * BALL_EXIT_SPEED_MULTIPLIER * 3.6,
                0.0, MAX_ESTIMATED_SPEED_KMH);
    }

    public static int sanitizeWeightKg(int bodyWeightKg) {
        if (bodyWeightKg < MIN_WEIGHT_KG || bodyWeightKg > MAX_WEIGHT_KG) {
            return DEFAULT_WEIGHT_KG;
        }
        return bodyWeightKg;
    }

    private static boolean validElapsedRealtime(long elapsedRealtimeMs) {
        return elapsedRealtimeMs >= 0L;
    }

    private static String classificationName(SwingDetector.SwingClass swingClass) {
        if (swingClass == SwingDetector.SwingClass.FOREHAND) return "forehand";
        if (swingClass == SwingDetector.SwingClass.BACKHAND) return "backhand";
        return "other";
    }

    private static String sanitizeClassification(String classification) {
        if ("forehand".equals(classification) || "backhand".equals(classification)) {
            return classification;
        }
        return "other";
    }

    private static double finiteNonNegative(double value) {
        return finiteInRange(value, 0.0, Double.MAX_VALUE);
    }

    private static double finiteInRange(double value, double minimum, double maximum) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return minimum;
        }
        return Math.max(minimum, Math.min(maximum, value));
    }
}
