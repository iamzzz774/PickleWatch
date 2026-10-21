package com.iamzz.picklewatch.core;

/** One safe back action for ordinary pages; never saves, deletes, syncs or exits a workout. */
public final class RoundBackPolicy {
    public static final String NONE = "";
    public static final String SYSTEM_BACK = "system_back";
    private RoundBackPolicy() { }

    public static String action(String state, String scene) {
        if (WorkoutFlowPolicy.isProtectedState(state)) return NONE;
        if ("hand editor".equals(scene) || "history delete confirmation".equals(scene)) return "cancel";
        if ("settings".equals(scene) || "history detail".equals(scene)) return "close";
        if ("history".equals(scene)) return "back";
        if ("summary".equals(scene) || WorkoutFlowPolicy.SUMMARY.equals(state)) return "home";
        return SYSTEM_BACK;
    }
}
