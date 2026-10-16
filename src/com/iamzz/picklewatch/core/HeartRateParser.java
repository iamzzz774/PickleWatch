package com.iamzz.picklewatch.core;

/** Extracts BPM without confusing OPPO PPG status/quality fields for heart rate. */
public final class HeartRateParser {
    private HeartRateParser() { }

    public static int extractStandard(float[] values) {
        return values == null || values.length == 0 ? 0 : plausible(values[0]);
    }

    public static int extractVendorPpg(float[] values) {
        if (values == null) return 0;
        // OWW202 PPG_HRM is [status/quality, BPM, ...]. Slot 0 produced the
        // historical 41/45 artifacts. Read only the confirmed fixed BPM slot;
        // never scan later vendor fields that may look numerically plausible.
        return values.length < 2 ? 0 : plausible(values[1]);
    }

    private static int plausible(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) return 0;
        int rounded = Math.round(value);
        return rounded >= 50 && rounded <= 220 ? rounded : 0;
    }
}
