package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.phone.core.PhoneCoreTest;

public final class TestRunner {
    public static void main(String[] args) {
        SwingDetectorTest.runAll();
        SensorPairingPolicyTest.runAll();
        SessionMetricsTest.runAll();
        SessionRecordJsonTest.runAll();
        WorkoutFlowPolicyTest.runAll();
        ManualSyncPolicyTest.runAll();
        WatchWorkoutHostPolicyTest.runAll();
        RoundBackPolicyTest.runAll();
        HomePullSyncTest.runAll();
        HomeSyncFeedbackTest.runAll();
        WatchUiFormatTest.runAll();
        WatchUiLayoutTest.runAll();
        WorkoutStatusArcsTest.runAll();
        HeartRateZoneRingTest.runAll();
        RoundScreenTest.runAll();
        RoundInteractionTest.runAll();
        ScoreSideTouchTest.runAll();
        WorkoutSummaryDisplayTest.runAll();
        HoldCompletionPolicyTest.runAll();
        try {
            PendingSessionRepositoryTest.runAll();
        } catch (Exception exception) {
            throw new AssertionError("pending session repository tests failed", exception);
        }
        BleSyncProtocolTest.runAll();
        BatchSyncRetryPolicyTest.runAll();
        WatchCodePreservationTest.runAll();
        BlePeerTrustTest.runAll();
        PhoneCoreTest.runAll();
        StaticConfigurationTest.runAll();
        System.out.println(
                "PASS: watch lifecycle/UI/metrics/detection + system-bond BLE integrity/ACK + bounded packed batch policy"
                        + " + phone validation/storage/formatting + public X3 owned-host configuration");
    }
}
