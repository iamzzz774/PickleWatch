package com.iamzz.picklewatch.core;

/** Chooses whether the latest gyroscope sample is fresh enough for an accelerometer event. */
public final class SensorPairingPolicy {
    public static final long MAX_SENSOR_TIMESTAMP_DELTA_NS = 50_000_000L;
    public static final long MAX_RECEIPT_AGE_NS = 250_000_000L;

    private SensorPairingPolicy() {}

    public static boolean shouldPair(long accelerometerTimestampNs,
            long gyroscopeTimestampNs, long gyroscopeReceiptElapsedNs,
            long nowElapsedNs, boolean hasGyroscopeSample) {
        if (!hasGyroscopeSample) return false;
        if (accelerometerTimestampNs > 0L && gyroscopeTimestampNs > 0L) {
            long delta = safeAbsoluteDifference(
                    accelerometerTimestampNs, gyroscopeTimestampNs);
            if (delta <= MAX_SENSOR_TIMESTAMP_DELTA_NS) return true;
        }
        // Some OPPO watch HALs expose accelerometer and gyroscope timestamps from
        // incompatible/batched clocks. Receipt age is a bounded compatibility fallback.
        if (gyroscopeReceiptElapsedNs <= 0L || nowElapsedNs < gyroscopeReceiptElapsedNs) {
            return false;
        }
        return nowElapsedNs - gyroscopeReceiptElapsedNs <= MAX_RECEIPT_AGE_NS;
    }

    private static long safeAbsoluteDifference(long first, long second) {
        long difference = first - second;
        if (((first ^ second) & (first ^ difference)) < 0L) return Long.MAX_VALUE;
        return difference == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(difference);
    }
}
