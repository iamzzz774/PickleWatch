package com.iamzz.picklewatch.phone.core;

/** Phone-owned calorie estimate using the locally configured body weight. */
public final class PhoneCalorieEstimator {
    private static final double PICKLEBALL_MET = 6.0;
    private PhoneCalorieEstimator() { }

    public static double estimate(long activeDurationMs, int weightKg) {
        if (activeDurationMs <= 0L) return 0.0;
        int safeWeight = Math.max(40, Math.min(150, weightKg));
        return PICKLEBALL_MET * 3.5 * safeWeight / 200.0
                * (activeDurationMs / 60_000.0);
    }
}
