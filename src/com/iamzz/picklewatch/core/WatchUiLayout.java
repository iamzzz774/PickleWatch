package com.iamzz.picklewatch.core;

/**
 * Legacy native View spacing retained for the square/OWW202 UI.
 * Round MainActivity paths use RoundGeometry/RoundScreen instead.
 */
public final class WatchUiLayout {
    private WatchUiLayout() {}

    public static int dialogHorizontalInsetDp(
            boolean roundLayout, int squareInsetDp) {
        return roundLayout ? 32 : squareInsetDp;
    }

    public static int dialogVerticalInsetDp(
            boolean roundLayout, int squareInsetDp) {
        return roundLayout ? 20 : squareInsetDp;
    }

    public static int controlHorizontalInsetDp(boolean roundLayout) {
        return roundLayout ? 24 : 18;
    }

    public static int recordingHorizontalInsetDp(boolean roundLayout) {
        return roundLayout ? 21 : 8;
    }

    public static int summaryBottomInsetDp(boolean roundLayout) {
        // On the 466 px X2 display this leaves 116 px below the final action
        // row, keeping both wide button corners inside the physical circle.
        return roundLayout ? 58 : 14;
    }

    public static int historyBottomInsetDp(boolean roundLayout) {
        return roundLayout ? 52 : 0;
    }
}
