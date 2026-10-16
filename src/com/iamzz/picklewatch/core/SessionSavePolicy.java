package com.iamzz.picklewatch.core;

/** Save defaults shared by watch session actions. */
public final class SessionSavePolicy {
    private SessionSavePolicy() { }

    /** Automatic transitions save every scored game, but skip untouched 0:0 sessions. */
    public static boolean shouldAutoSave(int myScore, int opponentScore) {
        return Math.max(0, myScore) != 0 || Math.max(0, opponentScore) != 0;
    }
}
