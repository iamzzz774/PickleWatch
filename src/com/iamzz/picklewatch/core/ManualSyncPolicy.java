package com.iamzz.picklewatch.core;

/** Sending is an explicit post-workout action; never compete with calibration or recording. */
public final class ManualSyncPolicy {
    private ManualSyncPolicy() { }

    public static boolean maySync(String state, boolean otherWorkoutActive,
            boolean startPermissionPending) {
        return !otherWorkoutActive && !startPermissionPending
                && (WorkoutFlowPolicy.IDLE.equals(state) || WorkoutFlowPolicy.SUMMARY.equals(state));
    }
}
