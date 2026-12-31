package com.iamzz.picklewatch.core;

/**
 * Dependency-free motion detector. The classification is a configurable heuristic,
 * not a biomechanically validated model.
 */
public final class SwingDetector {
    public enum SwingClass {
        FOREHAND("正手"),
        BACKHAND("反手"),
        SERVE("发球"),
        OTHER("其他");

        private final String chineseLabel;

        SwingClass(String chineseLabel) {
            this.chineseLabel = chineseLabel;
        }

        public String getChineseLabel() {
            return chineseLabel;
        }
    }

    public static final class Config {
        public final boolean rightHanded;
        public final double accelerationThreshold;
        public final double gyroscopeThreshold;
        public final double combinedThreshold;
        public final double quietAccelerationThreshold;
        public final double quietGyroscopeThreshold;
        public final long cooldownNs;
        public final int quietSamplesToArm;
        public final double filterAlpha;
        public final double forehandGyroscopeZThreshold;
        public final double serveGyroscopeXThreshold;
        public final double serveAccelerationZThreshold;

        public Config(
                boolean rightHanded,
                double accelerationThreshold,
                double gyroscopeThreshold,
                double combinedThreshold,
                double quietAccelerationThreshold,
                double quietGyroscopeThreshold,
                long cooldownNs,
                int quietSamplesToArm,
                double filterAlpha,
                double forehandGyroscopeZThreshold,
                double serveGyroscopeXThreshold,
                double serveAccelerationZThreshold) {
            this.rightHanded = rightHanded;
            this.accelerationThreshold = accelerationThreshold;
            this.gyroscopeThreshold = gyroscopeThreshold;
            this.combinedThreshold = combinedThreshold;
            this.quietAccelerationThreshold = quietAccelerationThreshold;
            this.quietGyroscopeThreshold = quietGyroscopeThreshold;
            this.cooldownNs = cooldownNs;
            this.quietSamplesToArm = quietSamplesToArm;
            this.filterAlpha = filterAlpha;
            this.forehandGyroscopeZThreshold = forehandGyroscopeZThreshold;
            this.serveGyroscopeXThreshold = serveGyroscopeXThreshold;
            this.serveAccelerationZThreshold = serveAccelerationZThreshold;
        }

        public static Config rightHandedDefaults() {
            return handedDefaults(true);
        }

        public static Config leftHandedDefaults() {
            return handedDefaults(false);
        }

        public static Config handedDefaults(boolean rightHanded) {
            return new Config(
                    rightHanded,
                    2.4,
                    2.2,
                    2.05,
                    0.85,
                    0.8,
                    550_000_000L,
                    3,
                    0.65,
                    2.8,
                    5.0,
                    16.0);
        }
    }

    public static final class Result {
        private final boolean swing;
        private final SwingClass swingClass;
        private final double intensity;
        private final double filteredAcceleration;
        private final double filteredGyroscope;
        private final long eventTimestampNs;

        private Result(
                boolean swing,
                SwingClass swingClass,
                double intensity,
                double filteredAcceleration,
                double filteredGyroscope) {
            this(swing, swingClass, intensity, filteredAcceleration,
                    filteredGyroscope, Long.MIN_VALUE);
        }

        private Result(
                boolean swing, SwingClass swingClass, double intensity,
                double filteredAcceleration, double filteredGyroscope,
                long eventTimestampNs) {
            this.swing = swing;
            this.swingClass = swingClass;
            this.intensity = intensity;
            this.filteredAcceleration = filteredAcceleration;
            this.filteredGyroscope = filteredGyroscope;
            this.eventTimestampNs = eventTimestampNs;
        }

        public boolean isSwing() {
            return swing;
        }

        public SwingClass getSwingClass() {
            return swingClass;
        }

        public double getIntensity() {
            return intensity;
        }

        public double getFilteredAcceleration() {
            return filteredAcceleration;
        }

        public double getFilteredGyroscope() {
            return filteredGyroscope;
        }

        public long getEventTimestampNs() {
            return eventTimestampNs;
        }
    }

    private final Config config;
    private double calibrationAccelerationSum;
    private double calibrationGyroscopeSum;
    private int calibrationSampleCount;
    private double baselineAcceleration = 9.80665;
    private double baselineGyroscope;
    private double filteredAcceleration;
    private double filteredGyroscope;
    private static final long PEAK_CAPTURE_NS = 180_000_000L;

    private long lastSwingTimestampNs = Long.MIN_VALUE;
    private int quietSampleCount;
    private boolean armed;
    private int swingCount;
    private boolean capturingPeak;
    private long peakCaptureEndNs;
    private long lastCaptureSampleNs = Long.MIN_VALUE;
    private double peakAcceleration;
    private double peakGyroscope;
    private double peakAbsGz;
    private float signedPeakGz;
    private double integratedGx;
    private double integratedGy;
    private double integratedGz;
    private long peakTimestampNs;
    private float peakAx, peakAy, peakAz, peakGx, peakGy, peakGz;

    public SwingDetector(Config config) {
        if (config == null) {
            throw new IllegalArgumentException("config == null");
        }
        this.config = config;
    }

    public void addCalibrationSample(
            float ax, float ay, float az,
            float gx, float gy, float gz) {
        if (!allFinite(ax, ay, az, gx, gy, gz)) {
            return;
        }
        calibrationAccelerationSum += magnitude(ax, ay, az);
        calibrationGyroscopeSum += magnitude(gx, gy, gz);
        calibrationSampleCount++;
    }

    public void finishCalibration() {
        if (calibrationSampleCount > 0) {
            baselineAcceleration = calibrationAccelerationSum / calibrationSampleCount;
            baselineGyroscope = calibrationGyroscopeSum / calibrationSampleCount;
        }
        resetDetectionState();
    }

    public void resetDetectionState() {
        filteredAcceleration = 0.0;
        filteredGyroscope = 0.0;
        lastSwingTimestampNs = Long.MIN_VALUE;
        quietSampleCount = 0;
        armed = false;
        swingCount = 0;
        capturingPeak = false;
        peakCaptureEndNs = Long.MIN_VALUE;
        lastCaptureSampleNs = Long.MIN_VALUE;
        peakAcceleration = 0.0;
        peakGyroscope = 0.0;
        peakAbsGz = 0.0;
        signedPeakGz = 0.0f;
        integratedGx = 0.0;
        integratedGy = 0.0;
        integratedGz = 0.0;
    }

    public Result update(
            long timestampNs,
            float ax, float ay, float az,
            float gx, float gy, float gz) {
        if (!allFinite(ax, ay, az, gx, gy, gz)) {
            return new Result(false, SwingClass.OTHER, 0.0,
                    filteredAcceleration, filteredGyroscope);
        }
        double accelerationDeviation = Math.abs(magnitude(ax, ay, az) - baselineAcceleration);
        double gyroscopeMotion = Math.max(0.0, magnitude(gx, gy, gz) - baselineGyroscope);
        double alpha = clamp(config.filterAlpha, 0.05, 1.0);

        filteredAcceleration = alpha * accelerationDeviation
                + (1.0 - alpha) * filteredAcceleration;
        filteredGyroscope = alpha * gyroscopeMotion
                + (1.0 - alpha) * filteredGyroscope;

        if (capturingPeak) {
            capturePeak(timestampNs, accelerationDeviation, gyroscopeMotion,
                    ax, ay, az, gx, gy, gz);
            if (timestampNs < peakCaptureEndNs) {
                return new Result(false, SwingClass.OTHER, 0.0,
                        filteredAcceleration, filteredGyroscope);
            }
            capturingPeak = false;
            swingCount++;
            double peakCombined = peakAcceleration / config.accelerationThreshold
                    + peakGyroscope / config.gyroscopeThreshold;
            double intensity = clamp(20.0 + 80.0
                    * (1.0 - Math.exp(-Math.max(0.0,
                    peakCombined - config.combinedThreshold) / 8.0)), 1.0, 99.0);
            return new Result(true,
                    classifyWindow(),
                    intensity, peakAcceleration, peakGyroscope, peakTimestampNs);
        }

        boolean cooldownComplete = lastSwingTimestampNs == Long.MIN_VALUE
                || timestampNs - lastSwingTimestampNs >= config.cooldownNs;
        boolean isQuiet = filteredAcceleration <= config.quietAccelerationThreshold
                && filteredGyroscope <= config.quietGyroscopeThreshold;

        if (cooldownComplete && isQuiet) {
            quietSampleCount++;
            if (quietSampleCount >= config.quietSamplesToArm) {
                armed = true;
            }
        } else if (!isQuiet) {
            quietSampleCount = 0;
        }

        double combined = filteredAcceleration / config.accelerationThreshold
                + filteredGyroscope / config.gyroscopeThreshold;
        boolean swing = armed
                && cooldownComplete
                && filteredAcceleration >= config.accelerationThreshold
                && filteredGyroscope >= config.gyroscopeThreshold
                && combined >= config.combinedThreshold;

        if (!swing) {
            return new Result(false, SwingClass.OTHER, 0.0,
                    filteredAcceleration, filteredGyroscope);
        }

        armed = false;
        quietSampleCount = 0;
        lastSwingTimestampNs = timestampNs;
        capturingPeak = true;
        peakCaptureEndNs = timestampNs + PEAK_CAPTURE_NS;
        lastCaptureSampleNs = Long.MIN_VALUE;
        peakAcceleration = 0.0;
        peakGyroscope = 0.0;
        peakAbsGz = 0.0;
        signedPeakGz = 0.0f;
        integratedGx = 0.0;
        integratedGy = 0.0;
        integratedGz = 0.0;
        capturePeak(timestampNs, accelerationDeviation, gyroscopeMotion,
                ax, ay, az, gx, gy, gz);
        return new Result(false, SwingClass.OTHER, 0.0,
                filteredAcceleration, filteredGyroscope);
    }

    private void capturePeak(long timestampNs,
            double accelerationDeviation, double gyroscopeMotion,
            float ax, float ay, float az, float gx, float gy, float gz) {
        double dtSeconds = 0.02;
        if (lastCaptureSampleNs != Long.MIN_VALUE && timestampNs > lastCaptureSampleNs) {
            dtSeconds = clamp((timestampNs - lastCaptureSampleNs) / 1_000_000_000.0,
                    0.001, 0.05);
        }
        lastCaptureSampleNs = timestampNs;
        integratedGx += gx * dtSeconds;
        integratedGy += gy * dtSeconds;
        integratedGz += gz * dtSeconds;
        if (Math.abs(gz) >= peakAbsGz) {
            peakAbsGz = Math.abs(gz);
            signedPeakGz = gz;
        }
        peakAcceleration = Math.max(peakAcceleration, accelerationDeviation);
        if (gyroscopeMotion >= peakGyroscope) {
            peakGyroscope = gyroscopeMotion;
            peakTimestampNs = timestampNs;
            peakAx = ax; peakAy = ay; peakAz = az;
            peakGx = gx; peakGy = gy; peakGz = gz;
        }
    }

    private SwingClass classifyWindow() {
        double absIntZ = Math.abs(integratedGz);
        double absIntX = Math.abs(integratedGx);
        boolean hasSignificantZ = absIntZ >= 0.14 || peakAbsGz >= config.gyroscopeThreshold;
        boolean zDominatesX = absIntZ >= absIntX * 0.40;
        if (hasSignificantZ && zDominatesX) {
            double directionZ = integratedGz != 0.0 ? integratedGz : signedPeakGz;
            boolean forehandDirection = config.rightHanded ? directionZ < 0.0 : directionZ > 0.0;
            return forehandDirection ? SwingClass.FOREHAND : SwingClass.BACKHAND;
        }
        return SwingClass.OTHER;
    }

    public double getBaselineAcceleration() {
        return baselineAcceleration;
    }

    public double getBaselineGyroscope() {
        return baselineGyroscope;
    }

    public int getSwingCount() {
        return swingCount;
    }

    private static double magnitude(float x, float y, float z) {
        return Math.sqrt((double) x * x + (double) y * y + (double) z * z);
    }

    private static boolean allFinite(
            float ax, float ay, float az,
            float gx, float gy, float gz) {
        return isFinite(ax) && isFinite(ay) && isFinite(az)
                && isFinite(gx) && isFinite(gy) && isFinite(gz);
    }

    private static boolean isFinite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
