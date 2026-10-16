package com.iamzz.picklewatch.core;

public final class HoldCompletionPolicyTest {
    private HoldCompletionPolicyTest() {
    }

    public static void runAll() {
        assertFalse(HoldCompletionPolicy.completesWhenProgressFills());
        assertFalse(HoldCompletionPolicy.completesOnRelease(true, false, true));
        assertFalse(HoldCompletionPolicy.completesOnRelease(true, true, false));
        assertFalse(HoldCompletionPolicy.completesOnRelease(false, true, true));
        assertTrue(HoldCompletionPolicy.completesOnRelease(true, true, true));
    }

    private static void assertTrue(boolean value) {
        if (!value) throw new AssertionError("expected true");
    }

    private static void assertFalse(boolean value) {
        if (value) throw new AssertionError("expected false");
    }
}
