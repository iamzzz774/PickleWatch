package com.iamzz.picklewatch.core;

public final class WatchUiLayoutTest {
    public static void runAll() {
        assertEquals(32, WatchUiLayout.dialogHorizontalInsetDp(true, 8));
        assertEquals(8, WatchUiLayout.dialogHorizontalInsetDp(false, 8));
        assertEquals(12, WatchUiLayout.dialogHorizontalInsetDp(false, 12));
        assertEquals(20, WatchUiLayout.dialogVerticalInsetDp(true, 8));
        assertEquals(8, WatchUiLayout.dialogVerticalInsetDp(false, 8));
        assertEquals(24, WatchUiLayout.controlHorizontalInsetDp(true));
        assertEquals(18, WatchUiLayout.controlHorizontalInsetDp(false));
        assertEquals(21, WatchUiLayout.recordingHorizontalInsetDp(true));
        assertEquals(8, WatchUiLayout.recordingHorizontalInsetDp(false));
        assertEquals(58, WatchUiLayout.summaryBottomInsetDp(true));
        assertEquals(14, WatchUiLayout.summaryBottomInsetDp(false));
        assertEquals(52, WatchUiLayout.historyBottomInsetDp(true));
        assertEquals(0, WatchUiLayout.historyBottomInsetDp(false));
    }

    private static void assertEquals(int expected, int actual) {
        if (expected != actual) {
            throw new AssertionError(
                    "expected " + expected + " but was " + actual);
        }
    }
}
