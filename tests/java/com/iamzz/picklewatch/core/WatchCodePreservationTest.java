package com.iamzz.picklewatch.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Source integration gates complement executable metrics, history, gesture and BLE suites. */
public final class WatchCodePreservationTest {
    public static void main(String[] args) throws Exception {
        runAll();
        PendingSessionRepositoryTest.runAll();
        System.out.println("PASS: watch obsolete-code absence, active-path contracts and history byte preservation");
    }

    public static void runAll() {
        try {
            String main = source("MainActivity.java");
            String store = source("SessionStore.java");
            String repository = source("core/PendingSessionRepository.java");
            for (String retired : new String[]{"openForAppend(", "appendSample(", "appendHeartRate(",
                    "appendEvent(", "appendEventDurably(", "pauseAndClose(", "getLastError(",
                    "cleanupExistingZeroScoreRecords(", "ZERO_SCORE_CLEANUP_DONE"}) {
                check(!store.contains(retired) && !main.contains(retired), "retired sink/migration: " + retired);
            }
            check(!repository.contains("removeZeroScoreRecords(") && !repository.contains("optionalLongValue("),
                    "no dormant score-based history deletion");
            check(!main.contains("cancelCountdown(") && !main.contains("weightedWrap(")
                    && !main.contains("recordScoreEvent("), "unused Activity wrappers absent");
            check(store.contains("void complete(SessionMetrics.Snapshot snapshot, long endedEpochMs)")
                    && store.contains("writeAtomically(new File(sessionsDirectory, sessionId + \".json\")")
                    && store.contains("SessionRecordJson.build("), "durable compact summary retained");
            for (String active : new String[]{"metrics.start(", "metrics.pause(", "metrics.resume(",
                    "metrics.addHeartRate(", "metrics.addSwing(", "SensorPairingPolicy.shouldPair(",
                    "detector.addCalibrationSample(", "detector.finishCalibration(", "sessionStore.complete(",
                    "metrics.incrementMyScore()", "metrics.incrementOpponentScore()",
                    "metrics.decrementMyScore()", "metrics.decrementOpponentScore()"}) {
                check(main.contains(active), "active workout path retained: " + active);
            }
            String peer = source("WatchPeerStore.java");
            String ble = source("BleSyncManager.java");
            check(!peer.contains("pinIfFirst(") && !ble.contains("pinIfFirst("), "misleading pin alias absent");
            check(peer.contains("BlePeerTrust.evaluate(address(device), isBonded(device))"), "system bond decision retained");
            check(ble.contains("WatchPeerStore.isAllowed(appContext, device)")
                    && ble.contains("ackGate.accept(activeSessionId, envelope, copiedValue)")
                    && ble.contains("WorkoutProtectionService.startSync("), "bond, envelope ACK and sync protection retained");
            String hold = source("HoldProgressButton.java");
            check(hold.contains("DEFAULT_HOLD_DURATION_MS = HoldCompletionPolicy.DURATION_MS")
                    && hold.contains("progressTicker") && hold.contains("case MotionEvent.ACTION_UP:")
                    && HoldCompletionPolicy.DURATION_MS == 850L, "850ms release hold retained");
            check(!source("WorkoutProtectionService.java").contains("startTransferProtection("), "unused service wrapper absent");
            check(!source("core/HeartRateParser.java").contains("int extract(float[]"), "unused heart alias absent");
            check(!source("RoundScreenView.java").contains("currentFrame("), "unused frame accessor absent");
        } catch (java.io.IOException exception) { throw new AssertionError(exception); }
    }

    private static String source(String relative) throws java.io.IOException {
        return new String(Files.readAllBytes(Paths.get(System.getProperty("picklewatch.root"),
                "src/com/iamzz/picklewatch", relative)), StandardCharsets.UTF_8);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
