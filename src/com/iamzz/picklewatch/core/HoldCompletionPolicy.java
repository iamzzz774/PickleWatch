package com.iamzz.picklewatch.core;

/** Pure-Java completion rule for hold-to-confirm watch actions. */
public final class HoldCompletionPolicy {
    /** Product-selected shorter deliberate hold; shared by round and square. */
    public static final long DURATION_MS = 850L;
    public static final double TOUCH_SLOP_DP = 12;
    public static boolean inside(double x, double y, double left, double top, double right, double bottom, double slop) {
        return x >= left-slop && x <= right+slop && y >= top-slop && y <= bottom+slop;
    }
    private HoldCompletionPolicy() {
    }

    /** Filling the border only arms the action; it must not open the next UI. */
    public static boolean completesWhenProgressFills() {
        return false;
    }

    /** Completion occurs only when the armed pointer is released in bounds. */
    public static boolean completesOnRelease(
            boolean holding, boolean armed, boolean pointerInside) {
        return holding && armed && pointerInside;
    }
}
