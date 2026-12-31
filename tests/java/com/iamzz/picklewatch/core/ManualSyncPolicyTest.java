package com.iamzz.picklewatch.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

final class ManualSyncPolicyTest {
    static void runAll() {
        check(SyncDisplay.usesWristHint("OWW261") && !SyncDisplay.usesWristHint("OWW251")
                && !SyncDisplay.usesWristHint(null), "wrist hint is separate from workout host gate");
        SyncDisplay display = new SyncDisplay();
        check(display.hold(10,true,true,false), "Home grace");
        check(display.hold(30009,true,true,false), "grace not renewed by renders");
        check(!display.hold(30010,true,true,false), "release idle Home");
        check(display.hold(30011,true,true,true), "BLE handshake after grace");
        check(display.hold(90000,true,true,true), "long batch stays protected");
        check(!display.hold(90010,true,true,false), "no extra delay after completion");
        check(display.hold(90100,true,false,true), "manual history sync");
        check(!display.hold(90200,false,true,true), "pause/destroy/workout release");
        check(display.hold(90300,true,true,false), "new Home entry");
        check(!display.hold(90400,true,false,false), "leave Home");
        System.out.println("SyncDisplay PASS grace/handshake/batch/release/focus/re-entry");
        int checked = 0;
        for (String state : new String[]{"IDLE", "SUMMARY", "COUNTDOWN", "RECORDING", "PAUSED", null, "unknown"}) {
            for (boolean active : new boolean[]{false, true}) {
                for (boolean pending : new boolean[]{false, true}) {
                    boolean expected = !active && !pending
                            && ("IDLE".equals(state) || "SUMMARY".equals(state));
                    check(ManualSyncPolicy.maySync(state, active, pending) == expected, "state / other host / permission boundary");
                    checked++;
                }
            }
        }
        try {
            Path root = Paths.get(System.getProperty("picklewatch.root", "."));
            String main = read(root, "src/com/iamzz/picklewatch/MainActivity.java");
            String manager = read(root, "src/com/iamzz/picklewatch/BleSyncManager.java");
            String finish = section(main, "private void finishSession(", "private void startNewSession()");
            check(finish.contains("sessionStore.complete(metrics.snapshot"), "save remains durable");
            check(!finish.contains("requestSessionSync(") && !finish.contains("syncBatch("), "End / Next only saves, no automatic BLE");
            check(finish.contains("startNextGame()"), "Next still enters new calibration");
            for (String method : new String[]{"private void requestSessionSync(boolean showToast)",
                    "private void requestBatchSync()", "private void syncNextBatchRecord()"}) {
                check(main.contains(method + " {\n        if (!canSyncNow()) return;"), "sync entry guarded: " + method);
            }
            check(main.contains("ManualSyncPolicy.maySync("), "production uses tested guard");
            check(main.contains("WorkoutActivity.hasActiveWorkout()"), "hidden workout host blocks launcher sync");
            check(main.contains("if (!canSyncNow()) return;\n            if (resumeBatch)"), "stale permission callback cannot start during workout");
            check(manager.contains("if (WorkoutActivity.hasActiveWorkout())"), "transport rejects workout before preparing radio");
            for (String start : new String[]{"requestStart()", "startCountdown()", "startNextGame()"}) {
                check(main.contains("private void " + start + " {\n        if (!canStartWorkoutNow()) return;"), "start waits for explicit sync: " + start);
            }
            check(main.contains("BleSyncManager.isTransferInProgress()"), "sync preparation and transport both block Start");
            check(main.contains("else if (\"sync_all\".equals(id)) requestBatchSync();"), "home event sends all pending");
            check(main.contains("pendingBatchSyncAfterBlePermission"), "manual sync supports permission request / resume");
            check(main.contains("SessionStore.deleteAcknowledged(MainActivity.this, entry.id, entry.jsonUtf8)"), "only durable exact-byte ACK cleans pending files");
            String countdown = section(main, "private void startCountdown()", "private void beginRecording()");
            check(!countdown.contains("missingBlePermissions"), "recording never requires BLE authorization");
        } catch (java.io.IOException e) { throw new AssertionError(e); }
        System.out.println("ManualSyncPolicyTest PASS " + checked + " state cases + auto-sync absence, explicit Home action and workout/permission guards");
    }
    private static String read(Path root, String path) throws java.io.IOException {
        return new String(Files.readAllBytes(root.resolve(path)), StandardCharsets.UTF_8);
    }
    private static String section(String source, String start, String end) {
        int a = source.indexOf(start), b = source.indexOf(end, a);
        check(a >= 0 && b > a, "source section exists: " + start);
        return source.substring(a, b);
    }
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
}
