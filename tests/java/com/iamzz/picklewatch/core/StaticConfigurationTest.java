package com.iamzz.picklewatch.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;

/** Repository-level regression checks for the public X3 build. */
public final class StaticConfigurationTest {
    private StaticConfigurationTest() { }

    public static void runAll() {
        Path root = Paths.get(System.getProperty("picklewatch.root", "."))
                .toAbsolutePath().normalize();
        try {
            String watchManifest = read(root.resolve("AndroidManifest.xml"));
            String phoneManifest = read(root.resolve("phone/AndroidManifest.xml"));
            String watchMain = read(root.resolve(
                    "src/com/iamzz/picklewatch/MainActivity.java"));
            String phoneMain = read(root.resolve(
                    "phone/src/com/iamzz/picklewatch/phone/MainActivity.java"));
            String phoneSettings = read(root.resolve(
                    "phone/src/com/iamzz/picklewatch/phone/PhoneSettingsStore.java"));
            String phoneSettingsActivity = read(root.resolve(
                    "phone/src/com/iamzz/picklewatch/phone/SettingsActivity.java"));
            String phoneBleReceiver = read(root.resolve(
                    "phone/src/com/iamzz/picklewatch/phone/BleReceiverServer.java"));
            String watchBleSync = read(root.resolve(
                    "src/com/iamzz/picklewatch/BleSyncManager.java"));
            String protectionService = read(root.resolve(
                    "src/com/iamzz/picklewatch/WorkoutProtectionService.java"));
            String buildScript = read(root.resolve("scripts/build_apk.sh"));
            String phoneBuildScript = read(root.resolve("scripts/build_phone_apk.sh"));
            String readme = read(root.resolve("README.md"));
            String bleProtocol = read(root.resolve(
                    "shared/src/com/iamzz/picklewatch/protocol/BleSyncProtocol.java"));


            verifiesWatchPermissionMatrix(watchManifest, watchMain);
            verifiesPhonePermissionMatrix(phoneManifest, phoneMain);
            verifiesForegroundNotification(watchManifest, protectionService);
            verifiesX3OwnedHost(root, watchManifest, watchMain, protectionService);
            verifiesPrivatePhoneWebDav(
                    root, watchManifest, phoneManifest, phoneMain,
                    phoneSettings, phoneSettingsActivity);
            verifiesSystemBondTrust(root, watchMain, phoneSettingsActivity, watchBleSync, phoneBleReceiver);
            verifiesReliableBatchSync(
                    watchMain, watchBleSync, phoneBleReceiver);
            verifiesScreenOffSafeSync(
                    watchManifest, watchBleSync, protectionService);
            verifiesSwingTimelineClockDomain(watchMain);
            for (String signal : new String[]{"ACTION_TIME_TICK", "ACTION_TIME_CHANGED",
                    "ACTION_TIMEZONE_CHANGED", "ACTION_SCREEN_ON"}) {
                assertContains(watchMain, "Intent." + signal, "home clock uses Android time/wake signal");
            }
            assertContains(watchMain, "if (hasFocus) refreshHomeClock();", "home clock catches up on focus");
            assertContains(watchMain, "if (!clock.equals(displayedHomeClock)) renderRoundHome(clock);",
                    "home clock does not redraw the same minute");
            assertContains(watchMain, "state != AppState.IDLE || historyVisible",
                    "home clock does not render workout or history");
            assertContains(watchManifest, "android:name=\".WorkoutActivity\"",
                    "X3 workout needs its own non-vendor host");
            assertContains(watchManifest, "oplus.screen_off_go_watch_timeout_ms",
                    "X3 firmware timeout must be configured per workout Activity");
            assertContains(watchMain, "WorkoutActivity.resumeExistingWorkout(this)",
                    "launcher reentry must return to the existing workout, never a new session");
            assertContains(protectionService, "new Intent(context, WorkoutActivity.class)",
                    "X3 notification/start must use the app-owned workout host");
            String roundView = read(root.resolve("src/com/iamzz/picklewatch/RoundScreenView.java"));
            assertContains(watchMain, "WatchRoundPages.home", "round home must use shared renderer");
            for (String page : new String[]{"settings", "hand", "countdown", "active", "controls", "end", "summary", "history", "confirmation"})
                assertContains(watchMain, "WatchRoundPages." + page, "round page missing: " + page);
            assertNotContains(methodBody(watchMain, "protected void onCreate", "protected void onResume"),
                    "cleanupExistingZeroScoreRecords", "startup must preserve existing histories");
            assertNotContains(watchMain, "isOppoProtectedWorkoutHost", "retired host handoff removed");
            assertContains(roundView, "paint.getTextBounds", "actual glyph bbox required");
            assertContains(roundView, "paint.getFontMetrics", "actual fontmetrics required");
            assertContains(roundView, "getWidth() / (double) density", "use runtime viewport width");
            assertNotContains(roundView, "canvas.scale", "paint/hits must share coordinates");
            assertContains(roundView, "RoundInteraction", "production must use tested pointer policy");
            assertNotContains(watchMain, "RoundPreviewData", "fixtures must never be injected in production");
            assertNotContains(watchManifest, "preview", "preview entry must not ship");
            assertNotContains(watchManifest, "android:debuggable=\"true\"", "release must not be debuggable");

            assertNotContains(phoneManifest, "android.permission.CAMERA", "不得残留相机权限");
            assertNotContains(phoneManifest, "CameraCaptureActivity", "不得残留拍摄 Activity");
            assertNotContains(phoneManifest, "VideoReviewActivity", "不得残留视频复核 Activity");
            assertNotContains(watchMain, "cameraMode", "不得残留遥控拍摄模式");
            assertNotContains(phoneMain, "VideoReview", "不得残留视频复核入口");
            assertNotContains(read(root.resolve("phone/src/com/iamzz/picklewatch/phone/PhoneUi.java")),
                    "TAB_CAPTURE", "不得残留拍摄底栏");
            assertContains(phoneMain, "addSwingAnalysis(content", "必须保留逐拍分析");
            verifiesVersions(watchManifest, phoneManifest, buildScript,
                    phoneBuildScript, readme);
        } catch (IOException exception) {
            throw new AssertionError("static configuration test failed", exception);
        }
    }

    private static void verifiesWatchPermissionMatrix(
            String manifest, String mainActivity) {
        assertPermission(manifest, "BLUETOOTH_ADVERTISE");
        assertPermission(manifest, "BLUETOOTH_CONNECT");
        assertPermission(manifest, "POST_NOTIFICATIONS");
        assertPermissionWithMaxSdk(manifest, "BLUETOOTH", 30);
        assertPermissionWithMaxSdk(manifest, "BLUETOOTH_ADMIN", 30);
        assertNotContains(manifest, "android.permission.BLUETOOTH_SCAN",
                "手表 peripheral 不得声明扫描权限");
        assertNotContains(manifest, "android.permission.ACCESS_FINE_LOCATION",
                "手表 API 30 以下 peripheral 不得声明定位权限");

        String requestStart = methodBody(mainActivity,
                "private void requestStart()", "private void requestBodySensorsOrStart()");
        assertNotContains(requestStart, "missingBlePermissions",
                "开始运动不得提前请求 BLE 权限");
        assertContains(requestStart, "Manifest.permission.POST_NOTIFICATIONS",
                "Android 13+ 首次开始运动前应按需请求通知权限");
        assertContains(requestStart, "PREF_NOTIFICATION_PERMISSION_REQUESTED",
                "通知权限只应在首次开始运动时提示");

        String notificationResult = methodBody(mainActivity,
                "} else if (requestCode == REQUEST_NOTIFICATIONS) {",
                "} else if (requestCode == REQUEST_BLE_SYNC) {");
        assertContains(notificationResult, "requestBodySensorsOrStart();",
                "拒绝通知权限后仍必须继续开始运动");
        assertNotContains(notificationResult, "grantResults",
                "通知权限结果不得成为开始运动的条件");

        String blePermissions = methodBody(mainActivity,
                "private String[] missingBlePermissions()",
                "private static boolean allPermissionsGranted");
        assertContains(blePermissions, "Manifest.permission.BLUETOOTH_ADVERTISE",
                "手表广播需要 ADVERTISE 权限");
        assertContains(blePermissions, "Manifest.permission.BLUETOOTH_CONNECT",
                "手表 GATT peripheral 需要 CONNECT 权限");
        assertNotContains(blePermissions, "BLUETOOTH_SCAN",
                "手表运行时不得请求扫描权限");
        assertNotContains(blePermissions, "ACCESS_FINE_LOCATION",
                "手表运行时不得请求定位权限");

        assertNotContains(mainActivity, "WatchSettingsReceiver",
                "手表不得保留手机体重设置接收器");
        assertNotContains(mainActivity, "请在手机端设置",
                "手表设置页不得保留体重同步提示");
    }

    private static void verifiesPhonePermissionMatrix(
            String manifest, String mainActivity) {
        assertPermissionWithMaxSdk(manifest, "ACCESS_FINE_LOCATION", 30);
        assertPermissionWithMaxSdk(manifest, "BLUETOOTH", 30);
        assertPermissionWithMaxSdk(manifest, "BLUETOOTH_ADMIN", 30);
        assertPermission(manifest, "BLUETOOTH_SCAN");
        assertPermission(manifest, "BLUETOOTH_CONNECT");
        assertNotContains(manifest, "android.permission.BLUETOOTH_ADVERTISE",
                "手机 central 不得声明广播权限");
        String receiving = methodBody(mainActivity,
                "private void requestReceiving()", "private void startReceiving()");
        assertContains(receiving, "Build.VERSION.SDK_INT >= 31",
                "手机 API 31+ 应请求现代 BLE 权限");
        assertContains(receiving, "Manifest.permission.ACCESS_FINE_LOCATION",
                "手机 API 23-30 扫描前应动态请求定位权限");
    }

    private static void verifiesForegroundNotification(
            String manifest, String service) {
        assertContains(manifest, "android:foregroundServiceType=\"health|dataSync\"",
                "同一保护服务必须声明运动与同步前台类型");
        assertContains(service, "PendingIntent.FLAG_IMMUTABLE",
                "通知 PendingIntent 必须不可变");
        assertContains(service, "Notification.VISIBILITY_PRIVATE",
                "锁屏运动通知必须为 PRIVATE");
        assertNotContains(service, "Notification.VISIBILITY_PUBLIC",
                "锁屏运动通知不得公开内容");
        String notificationResult = methodBody(service,
                "private Notification buildNotification()",
                "private String notificationStateText()");
        assertContains(notificationResult, ".setOngoing(true)",
                "运动前台服务通知必须持续显示");
    }

    private static void verifiesX3OwnedHost(
            Path root, String manifest, String mainActivity, String service) throws IOException {
        for (String source : new String[]{manifest, mainActivity, service}) {
            assertNotContains(source, "com.gotokeep", "no third-party namespace may ship");
            assertNotContains(source, "OWW202", "retired Watch 2 paths removed");
            assertNotContains(source, "TIMEOUT_GO_TO_WATCH", "retired firmware broadcast removed");
        }
        assertContains(service, "new Intent(context, WorkoutActivity.class)", "app-owned workout host");
        assertContains(mainActivity, "PowerManager.SCREEN_BRIGHT_WAKE_LOCK", "preserve tested X3 screen lock");
        assertContains(mainActivity, "scheduleWorkoutPageRestore", "preserve X3 screen-on restoration");
        assertContains(service, "refreshCpuWakeLock()", "preserve X3 CPU lifecycle protection");
    }

    private static void verifiesPrivatePhoneWebDav(
            Path root, String watchManifest, String phoneManifest,
            String phoneMain, String phoneSettings, String settingsActivity) {
        assertNotContains(watchManifest, "android.permission.INTERNET",
                "手表端仍应保持离线");
        assertContains(phoneManifest, "android.permission.INTERNET",
                "手机私用版 WebDAV 需要网络权限");
        assertTrue(Files.exists(root.resolve(
                        "phone/src/com/iamzz/picklewatch/phone/WebDavBackupManager.java")),
                "手机私用版必须包含 WebDAV 备份实现");
        assertTrue(Files.exists(root.resolve(
                        "phone/src/com/iamzz/picklewatch/phone/core/WebDavEndpoint.java")),
                "手机私用版必须包含 WebDAV 地址规范化实现");
        assertNotContains(phoneMain, "retainSupportedSettings",
                "私用版不得再清理 WebDAV 设置字段");
        assertContains(phoneSettings, "webDavUrl", "必须持久化 WebDAV 地址");
        assertContains(phoneSettings, "webDavUser", "必须持久化 WebDAV 用户名");
        assertContains(phoneSettings, "webDavPassword", "必须持久化 WebDAV 应用密码");
        assertContains(phoneSettings, "saveWebDav", "必须支持保存 WebDAV 设置");
        assertContains(settingsActivity, "WebDAV 备份", "设置页必须恢复 WebDAV 区域");
        assertContains(settingsActivity, "runBackup()", "设置页必须支持立即备份");
        assertContains(settingsActivity, "runRestore()", "设置页必须支持从备份恢复");
    }

    private static void verifiesSystemBondTrust(Path root, String watchMain, String settings,
            String watchBle, String phoneBle) throws IOException {
        for (String path : new String[]{"src/com/iamzz/picklewatch/WatchPeerStore.java",
                "phone/src/com/iamzz/picklewatch/phone/PhonePeerStore.java"}) {
            String source = read(root.resolve(path));
            assertContains(source, "BlePeerTrust.evaluate(address(device), isBonded(device))", "production stores must use tested bond policy");
            assertContains(source, "device.getBondState() == BluetoothDevice.BOND_BONDED", "Android bond is required");
            assertNotContains(source, "pinIfFirst", "retired pin wrapper must be removed");
            for (String forbidden : new String[]{"getSharedPreferences", "putString", "rawPinned", "remove(", "hasPinnedPeer"})
                assertNotContains(source, forbidden, "retired app pin must neither gate nor mutate preferences");
        }
        assertContains(watchBle, "BlePeerTrust.isActivePeer(", "actual transfer must use tested active peer guard");
        assertContains(watchBle, "if (!phone.equals(device)) rejectConnection", "second bonded client must not replace active phone");
        assertContains(watchBle, "PERMISSION_READ_ENCRYPTED", "encrypted data preserved");
        assertContains(watchBle, "PERMISSION_WRITE_ENCRYPTED", "encrypted ACK/CCCD preserved");
        assertFalse(watchBle.contains("PERMISSION_WRITE_ENCRYPTED_MITM"),
                "reuse system encrypted bond without requiring a new MITM pairing");
        assertContains(phoneBle, "if (success) { failures = 0; lastFailure = \"\"; }",
                "successful transfer clears stale failure and backoff");
        assertContains(phoneBle, "需系统蓝牙配对", "missing system bond must be visible");
        assertContains(phoneBle, "if (!BlePeerTrust.isAllowed(decision))", "scan path uses system bond policy");
        for (String source : new String[]{watchMain, settings}) {
            assertContains(source, "系统蓝牙配对", "system pairing label required");
            assertNotContains(source, "hasPinnedPeer", "UI cannot use obsolete pin state");
            assertNotContains(source, "重置绑定", "no separate reset flow");
            assertNotContains(source, "重置蓝牙绑定", "no separate reset flow");
        }
        for (String source : new String[]{watchBle, phoneBle}) {
            for (String forbidden : new String[]{"createBond(", "removeBond(", "adapter.disable(", "non-pinned", "非固定"})
                assertNotContains(source, forbidden, "no auto pairing, unpairing, global reset or stale pin status");
            assertContains(source, "epoch.matches", "exact transport/epoch guards preserved");
        }
    }

    private static void verifiesReliableBatchSync(
            String watchMain, String watchBleSync, String phoneBleReceiver) {
        assertContains(watchMain, "BatchSyncRetryPolicy.stopBatchAfterFailure()",
                "失败必须停止批次并保留当前和剩余记录");
        assertNotContains(watchMain, "BatchSyncRetryPolicy.canRetry(batchSyncAttempt)",
                "不得自动重试或跳过失败记录");
        assertContains(watchMain, "BleSyncManager.get(this).syncBatch(sources",
                "同步全部必须真实打包而非每条重连");
        assertNotContains(watchMain, "syncSummaryFile(record.file, record.id, false, new SyncCompletion()",
                "全部同步不得调用旧逐条连接循环");
        assertContains(watchMain, "entry.id, entry.jsonUtf8",
                "批量清理必须检查被确认的原始字节");
        assertContains(phoneBleReceiver, "BleStoredTransfer.store(repository, envelope",
                "手机必须走全部成员验证与持久存储");
        assertContains(phoneBleReceiver, "BleTransferPolicy.rescanDelay(failures)",
                "连续失败必须有上限退避");
        assertContains(phoneBleReceiver, "BleTransferPolicy.ackMtuReady",
                "完整认证ACK要求实际MTU至少35");
        assertContains(phoneBleReceiver, "gatt != exactGatt",
                "持久存储完成必须绑定确切连接");
        assertContains(watchBleSync, "ackGate.finalSubmitted(accepted)",
                "END提交结果必须进入实际ACK门控");
        assertContains(watchBleSync, "ackGate.finalConfirmed(true)",
                "最终indication成功后才可提交同步成功");
        assertNotContains(phoneBleReceiver, "hasSecurePermissions",
                "手机不得依赖不会从远端 GATT 可靠传输的权限位");
        assertNotContains(phoneBleReceiver, "getPermissions()",
                "手机不得读取不会从远端可靠传输的 CCCD 本地权限位");
        assertContains(phoneBleReceiver, "PhonePeerStore.isAllowed",
                "手机必须继续校验系统已配对手表");
        assertNotContains(watchBleSync, "settingsCharacteristic",
                "手表记录同步 GATT 不得保留体重设置写入特征");
        assertNotContains(watchBleSync, "WatchSettingsStore",
                "手表记录同步不得再持久化手机下发体重");
        assertContains(phoneBleReceiver, "isSessionDiscoveryMarker",
                "手机必须按广播模式决定是否接收记录");
    }


    private static void verifiesScreenOffSafeSync(
            String manifest, String bleSync, String service) {
        assertNotContains(manifest, "BleSyncProtectionService",
                "同步不得使用弱于运动页的独立保护服务");
        assertContains(bleSync, "WorkoutProtectionService.startSync(appContext)",
                "BLE 外设启动前必须复用运动页前台保护");
        assertContains(bleSync, "WorkoutProtectionService.stopSyncSoon(appContext)",
                "BLE 同步结束后必须延迟释放同一保护服务");
        assertContains(service, "STATE_SYNC",
                "运动保护服务必须包含同步保护状态");
        assertNotContains(service, "TIMEOUT_GO_TO_WATCH", "retired timeout recovery removed");
        assertContains(service, "new Intent(this, MainActivity.class)", "idle sync notification returns home");
        assertContains(service, "PowerManager.PARTIAL_WAKE_LOCK",
                "同步保护必须复用 CPU wake lock");
        assertContains(service, "START_STICKY",
                "保护服务被系统重建时必须恢复");
    }

    private static void verifiesSwingTimelineClockDomain(String mainActivity) {
        String swingHandling = methodBody(mainActivity,
                "if (result.isSwing()) {", "double estimatedSpeedKmh");
        assertContains(swingHandling,
                "long swingElapsedRealtimeMs = nowElapsedNs / 1_000_000L;",
                "逐拍时间必须使用当前回调的 elapsed realtime 时间轴");
        assertNotContains(swingHandling, "result.getEventTimestampNs()",
                "逐拍时间不得使用可能属于其他时钟域的 HAL 事件时间戳");
    }



    private static int count(String value, String token) {
        int found = 0;
        int offset = 0;
        while ((offset = value.indexOf(token, offset)) >= 0) {
            found++;
            offset += token.length();
        }
        return found;
    }

    private static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) {
            throw new AssertionError(message + "（期望 " + expected + "，实际 " + actual + "）");
        }
    }

    private static void verifiesVersions(
            String watchManifest, String phoneManifest,
            String buildScript, String phoneBuildScript, String readme) {
        assertContains(watchManifest, "android:versionName=\"1.6.34\"",
                "手表版本名错误");
        assertContains(watchManifest, "android:versionCode=\"87\"",
                "手表版本号错误");
        assertContains(phoneManifest, "android:versionName=\"2.7.25\"",
                "手机版本名错误");
        assertContains(phoneManifest, "android:versionCode=\"70\"",
                "手机版本号错误");
        assertContains(buildScript, "VERSION_NAME=\"1.6.34\"",
                "手表构建脚本版本名必须与 Manifest 一致");
        assertContains(buildScript, "VERSION_NAME=\"1.6.34\"",
                "圆屏构建脚本版本名必须与 README 一致");
        assertContains(buildScript, "VERSION_CODE=\"87\"",
                "手表构建脚本版本号必须与 Manifest 一致");
        assertContains(phoneBuildScript,
                "APK_FILE=\"$DIST_DIR/picklewatch-phone-v$PHONE_VERSION_NAME.apk\"",
                "手机构建产物必须包含 Manifest 版本名");
        assertContains(readme, "1.6.34（versionCode 87）", "README watch version matches manifest");
        assertContains(readme, "2.7.25（versionCode 70）", "README phone version matches manifest");
        assertContains(readme, "picklewatch-watch-x3.apk", "README X3 artifact matches build");
        assertNotContains(buildScript, "picklewatch-watch-square.apk", "retired square build removed");
        assertContains(readme, "picklewatch-phone-v2.7.25.apk",
                "README 手机产物名必须一致");
    }

    private static void assertPermission(String manifest, String permission) {
        assertContains(manifest, "android.permission." + permission,
                "缺少权限 " + permission);
    }

    private static void assertPermissionWithMaxSdk(
            String manifest, String permission, int maxSdk) {
        Pattern pattern = Pattern.compile("<uses-permission\\s+[^>]*android:name=\\\""
                + Pattern.quote("android.permission." + permission)
                + "\\\"[^>]*android:maxSdkVersion=\\\"" + maxSdk + "\\\"[^>]*/>");
        assertTrue(pattern.matcher(manifest).find(),
                permission + " 必须限制 maxSdkVersion=" + maxSdk);
    }

    private static String methodBody(String source, String start, String end) {
        int startIndex = source.indexOf(start);
        int endIndex = source.indexOf(end, startIndex + start.length());
        assertTrue(startIndex >= 0 && endIndex > startIndex,
                "无法定位静态测试目标：" + start);
        return source.substring(startIndex, endIndex);
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static void assertContains(String value, String expected, String message) {
        assertTrue(value.contains(expected), message);
    }

    private static void assertNotContains(String value, String unexpected, String message) {
        assertTrue(!value.contains(unexpected), message);
    }

    private static void assertFalse(boolean condition, String message) {
        assertTrue(!condition, message);
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class StaticReadException extends RuntimeException {
        final IOException cause;
        StaticReadException(IOException cause) {
            super(cause);
            this.cause = cause;
        }
    }
}