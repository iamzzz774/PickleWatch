package com.iamzz.picklewatch.core;

/** One APK, app-owned protected workout host for verified X2/X3 model families. */
public final class WatchWorkoutHostPolicy {
    public static boolean requiresProtectedHost(String model) {
        return "OWW251".equalsIgnoreCase(model) || "OWW261".equalsIgnoreCase(model);
    }
    private WatchWorkoutHostPolicy() { }
}
