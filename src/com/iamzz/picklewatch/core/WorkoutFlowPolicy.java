package com.iamzz.picklewatch.core;

/**
 * Pure-Java policy for the states that belong to the protected workout flow.
 *
 * <p>The UI and the protection service both use this definition so lifecycle
 * callbacks cannot accidentally release protection while calibrating, paused,
 * or viewing either workout page.</p>
 */
public final class WorkoutFlowPolicy {
    public static final String IDLE = "IDLE";
    public static final String COUNTDOWN = "COUNTDOWN";
    public static final String RECORDING = "RECORDING";
    public static final String PAUSED = "PAUSED";
    public static final String SUMMARY = "SUMMARY";

    private WorkoutFlowPolicy() {
    }

    public static boolean isProtectedState(String state) {
        return COUNTDOWN.equals(state)
                || RECORDING.equals(state)
                || PAUSED.equals(state);
    }

    public static boolean blocksOrdinaryExit(String state) {
        return isProtectedState(state);
    }

    public static boolean shouldHoldResources(String state) {
        return isProtectedState(state);
    }

    public static boolean shouldReleaseResources(String previousState, String nextState) {
        return isProtectedState(previousState) && !isProtectedState(nextState);
    }
}
