package com.iamzz.picklewatch.core;

public final class SensorPairingPolicyTest {
    public static void runAll() {
        assertTrue(SensorPairingPolicy.shouldPair(1_000_000_000L, 970_000_000L,
                2_000_000_000L, 2_400_000_000L, true), "hardware timestamps pair");
        assertTrue(SensorPairingPolicy.shouldPair(9_000_000_000L, 1_000_000_000L,
                2_000_000_000L, 2_200_000_000L, true), "receipt fallback pairs");
        assertFalse(SensorPairingPolicy.shouldPair(9_000_000_000L, 1_000_000_000L,
                2_000_000_000L, 2_250_000_001L, true), "stale receipt rejected");
        assertFalse(SensorPairingPolicy.shouldPair(1L, 1L, 1L, 1L, false),
                "missing gyro rejected");
        assertFalse(SensorPairingPolicy.shouldPair(9_000_000_000L, 1L, 20L, 19L, true),
                "backward receipt clock rejected");
    }
    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static void assertFalse(boolean value, String message) {
        if (value) throw new AssertionError(message);
    }
}
