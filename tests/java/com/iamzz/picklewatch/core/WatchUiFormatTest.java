package com.iamzz.picklewatch.core;

import java.util.TimeZone;

public final class WatchUiFormatTest {
    private WatchUiFormatTest() {
    }

    public static void runAll() {
        assertEquals("0", WatchUiFormat.compactCount(-1));
        assertEquals("999", WatchUiFormat.compactCount(999));
        assertEquals("1.0k", WatchUiFormat.compactCount(1_000));
        assertEquals("10k", WatchUiFormat.compactCount(9_999));
        assertEquals("999m+", WatchUiFormat.compactCount(Integer.MAX_VALUE));

        assertEquals("0.0", WatchUiFormat.compactDecimal(Double.NaN));
        assertEquals("99.9", WatchUiFormat.compactDecimal(99.94));
        assertEquals("100", WatchUiFormat.compactDecimal(100.4));
        assertEquals("1.0k", WatchUiFormat.compactDecimal(1_000.0));
        assertEquals("0", WatchUiFormat.speed(Double.POSITIVE_INFINITY));
        assertEquals("999", WatchUiFormat.speed(999.4));
        assertEquals("1.0k", WatchUiFormat.speed(1_000.0));

        assertEquals("最快 10km/h · 回合 12\n正 0  反 0  其他 1",
                WatchUiFormat.recordingDetails(10.0, 12, 0, 0, 1));
        String details = WatchUiFormat.recordingDetails(160.0, 999,
                9_999, 999, Integer.MAX_VALUE);
        assertEquals(2, details.split("\n", -1).length);
        if (!details.contains("回合") || details.contains("最长")) {
            throw new AssertionError("live details must show rally count but leave longest rally to summary");
        }

        assertFloatEquals(16.0f, WatchUiFormat.metricValueTextSizeSp("999"));
        assertFloatEquals(13.0f, WatchUiFormat.metricValueTextSizeSp("10.0k"));
        assertFloatEquals(13.0f, WatchUiFormat.metricValueTextSizeSp("999m+"));
        assertFloatEquals(11.0f, WatchUiFormat.metricValueTextSizeSp("999.9m"));

        assertEquals("00:00", WatchUiFormat.systemTime(
                0L, TimeZone.getTimeZone("UTC")));
        assertEquals("13:05", WatchUiFormat.systemTime(
                (13L * 60L + 5L) * 60_000L, TimeZone.getTimeZone("UTC")));
        TimeZone shanghai = TimeZone.getTimeZone("Asia/Shanghai");
        long midnight = 16L * 60L * 60_000L;
        assertEquals("23:59", WatchUiFormat.systemTime(midnight - 1L, shanghai));
        assertEquals("00:00", WatchUiFormat.systemTime(midnight, shanghai));
        assertEquals("16:00", WatchUiFormat.systemTime(midnight, TimeZone.getTimeZone("UTC")));
    }

    private static void assertEquals(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    private static void assertEquals(int expected, int actual) {
        if (expected != actual) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    private static void assertFloatEquals(float expected, float actual) {
        if (Math.abs(expected - actual) > 0.001f) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }
}
