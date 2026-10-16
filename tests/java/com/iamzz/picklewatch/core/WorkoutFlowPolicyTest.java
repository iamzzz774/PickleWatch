package com.iamzz.picklewatch.core;

public final class WorkoutFlowPolicyTest {
    private WorkoutFlowPolicyTest() {
    }

    public static void runAll() {
        assertFalse(WorkoutFlowPolicy.isProtectedState(WorkoutFlowPolicy.IDLE));
        assertTrue(WorkoutFlowPolicy.isProtectedState(WorkoutFlowPolicy.COUNTDOWN));
        assertTrue(WorkoutFlowPolicy.isProtectedState(WorkoutFlowPolicy.RECORDING));
        assertTrue(WorkoutFlowPolicy.isProtectedState(WorkoutFlowPolicy.PAUSED));
        assertFalse(WorkoutFlowPolicy.isProtectedState(WorkoutFlowPolicy.SUMMARY));

        assertTrue(WorkoutFlowPolicy.blocksOrdinaryExit(WorkoutFlowPolicy.COUNTDOWN));
        assertTrue(WorkoutFlowPolicy.blocksOrdinaryExit(WorkoutFlowPolicy.PAUSED));
        assertFalse(WorkoutFlowPolicy.blocksOrdinaryExit(WorkoutFlowPolicy.SUMMARY));

        assertTrue(WorkoutFlowPolicy.shouldHoldResources(WorkoutFlowPolicy.COUNTDOWN));
        assertTrue(WorkoutFlowPolicy.shouldHoldResources(WorkoutFlowPolicy.RECORDING));
        assertTrue(WorkoutFlowPolicy.shouldHoldResources(WorkoutFlowPolicy.PAUSED));
        assertFalse(WorkoutFlowPolicy.shouldHoldResources(WorkoutFlowPolicy.SUMMARY));

        assertFalse(WorkoutFlowPolicy.shouldReleaseResources(
                WorkoutFlowPolicy.RECORDING, WorkoutFlowPolicy.PAUSED));
        assertFalse(WorkoutFlowPolicy.shouldReleaseResources(
                WorkoutFlowPolicy.COUNTDOWN, WorkoutFlowPolicy.RECORDING));
        assertTrue(WorkoutFlowPolicy.shouldReleaseResources(
                WorkoutFlowPolicy.RECORDING, WorkoutFlowPolicy.SUMMARY));
        assertTrue(WorkoutFlowPolicy.shouldReleaseResources(
                WorkoutFlowPolicy.COUNTDOWN, WorkoutFlowPolicy.IDLE));
    }

    private static void assertTrue(boolean value) {
        if (!value) throw new AssertionError("expected true");
    }

    private static void assertFalse(boolean value) {
        if (value) throw new AssertionError("expected false");
    }
}
