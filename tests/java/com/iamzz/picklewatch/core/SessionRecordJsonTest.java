package com.iamzz.picklewatch.core;

import java.nio.charset.StandardCharsets;

public final class SessionRecordJsonTest {
    public static void runAll() {
        writesBoundedEventsAndSessionHandedness();
        omitsOptionalEventsWhenRestoredLegacySnapshotHasNoTimeline();
    }

    private static void writesBoundedEventsAndSessionHandedness() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.start(1_000L);
        for (int index = 0; index < SessionMetrics.MAX_SWING_EVENTS + 1; index++) {
            metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 45.0,
                    1_000L + index, 36.0);
        }
        SessionMetrics.Snapshot snapshot = metrics.snapshot(
                2_000L + SessionMetrics.MAX_SWING_EVENTS);
        String json = SessionRecordJson.build(
                "session-left", 1_700_000_000_000L, 1_700_000_010_000L,
                snapshot, false);

        TestSupport.assertTrue(json.contains("\"handedness\":\"left\""),
                "JSON 必须写入本局真实左右手快照");
        TestSupport.assertTrue(json.contains("\"swing_events\":[{"),
                "新记录必须写入逐拍事件数组");
        TestSupport.assertTrue(json.contains("\"swing_events_truncated\":true"),
                "超限 JSON 必须写入截断标记");
        TestSupport.assertFalse(json.contains("sensor_samples"),
                "汇总 JSON 不得写入连续原始传感器数据");
        TestSupport.assertTrue(json.getBytes(StandardCharsets.UTF_8).length < 96 * 1024,
                "逐拍 JSON 应显著低于 128 KiB 接收上限");
    }

    private static void omitsOptionalEventsWhenRestoredLegacySnapshotHasNoTimeline() {
        SessionMetrics.Snapshot legacy = new SessionMetrics.Snapshot(
                60_000L, 2, 1, 1, 0, 0, 90.0, 50.0,
                0, 0L, 0, 0, 1, 0);
        String json = SessionRecordJson.build(
                "legacy-resume", 1_700_000_000_000L, 1_700_000_060_000L,
                legacy, true);
        TestSupport.assertFalse(json.contains("\"swing_events\""),
                "缺少旧逐拍历史时应省略可选数组，避免伪装为完整时间轴");
        TestSupport.assertFalse(json.contains("\"swing_events_truncated\""),
                "缺少旧逐拍历史时截断字段也必须成对省略");
    }
}
