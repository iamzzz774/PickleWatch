package com.iamzz.picklewatch.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.util.List;

public final class PendingSessionRepositoryTest {
    public static void runAll() throws Exception {
        listsNewestFirstAndParsesSummary();
        removesOnlyAcknowledgedSafeRecord();
        removesOnlyManuallyConfirmedSafeRecord();
        preservesZeroScoreAndHistoricalBytes();
    }

    private static void listsNewestFirstAndParsesSummary() throws Exception {
        File dir = temporaryDirectory("list");
        write(dir, "20260724-120000-000.json", json("old", 1000, 7, 1, 2));
        write(dir, "20260724-130000-000.json", json("new", 2000, 11, 5, 3));
        write(dir, "index.json", "[]");
        List<PendingSessionRepository.Record> rows = PendingSessionRepository.list(dir);
        TestSupport.assertEquals(2, rows.size(), "历史页只应列出独立会话汇总");
        TestSupport.assertEquals("20260724-130000-000", rows.get(0).id,
                "未同步记录应按开始时间倒序");
        TestSupport.assertEquals(11, rows.get(0).swings, "挥拍数解析错误");
        TestSupport.assertEquals(5, rows.get(0).scoreUs, "比分解析错误");
        deleteRecursively(dir);
    }

    private static void removesOnlyAcknowledgedSafeRecord() throws Exception {
        File dir = temporaryDirectory("remove");
        write(dir, "20260724-140000-000.json", json("one", 3000, 4, 2, 1));
        TestSupport.assertFalse(PendingSessionRepository.removeAcknowledged(dir, "../escape"),
                "不得接受路径穿越会话标识");
        TestSupport.assertTrue(PendingSessionRepository.removeAcknowledged(
                dir, "20260724-140000-000"), "手机确认后应删除对应手表汇总");
        TestSupport.assertEquals(0, PendingSessionRepository.list(dir).size(),
                "已同步记录不得继续出现在手表历史中");
        deleteRecursively(dir);
    }


    private static void removesOnlyManuallyConfirmedSafeRecord() throws Exception {
        File dir = temporaryDirectory("manual-remove");
        write(dir, "20260724-141000-000.json", json("manual", 3500, 6, 3, 2));
        write(dir, "20260724-142000-000.json", json("keep", 3600, 8, 4, 3));
        TestSupport.assertFalse(PendingSessionRepository.removeManually(dir, "../escape"),
                "手动删除也不得接受路径穿越会话标识");
        TestSupport.assertTrue(PendingSessionRepository.removeManually(
                dir, "20260724-141000-000"), "确认后应删除指定本地记录");
        TestSupport.assertTrue(new File(dir, "20260724-142000-000.json").isFile(),
                "手动删除不得影响其他记录");
        TestSupport.assertEquals(1, PendingSessionRepository.list(dir).size(),
                "手动删除后历史列表应立即减少一条");
        deleteRecursively(dir);
    }

    private static void preservesZeroScoreAndHistoricalBytes() throws Exception {
        File dir = temporaryDirectory("preserve-history");
        String[] names = {"zero.json", "scored.json", "legacy.json", "broken.json", "index.json"};
        String[] contents = {json("zero", 4000, 9, 0, 0),
                json("scored", 5000, 9, 1, 0),
                "{\"id\":\"legacy\",\"swings\":7}", "not-json", "[]"};
        try {
            for (int i = 0; i < names.length; i++) write(dir, names[i], contents[i]);
            for (int pass = 0; pass < 2; pass++) {
                List<PendingSessionRepository.Record> rows = PendingSessionRepository.list(dir);
                TestSupport.assertEquals(4, rows.size(), "listing must retain zero-score and legacy records");
                PendingSessionRepository.Record zero = null;
                for (PendingSessionRepository.Record row : rows) if ("zero".equals(row.id)) zero = row;
                TestSupport.assertTrue(zero != null, "unscored workouts remain pending");
                TestSupport.assertEquals(9, zero.swings, "unscored workout metrics retained");
                for (int i = 0; i < names.length; i++) {
                    byte[] actual = java.nio.file.Files.readAllBytes(new File(dir, names[i]).toPath());
                    TestSupport.assertTrue(java.util.Arrays.equals(contents[i].getBytes("UTF-8"), actual),
                            "listing must not rewrite or delete history: " + names[i]);
                }
            }
            TestSupport.assertTrue(PendingSessionRepository.removeAcknowledged(dir, "scored"),
                    "explicit ACK still removes only its target");
            TestSupport.assertTrue(new File(dir, "zero.json").isFile(),
                    "ACK for another record must preserve zero-score history");
        } finally { deleteRecursively(dir); }
    }

    private static String json(String id, long started, int swings, int us, int opponent) {
        return "{\"id\":\"" + id + "\",\"started_at_ms\":" + started
                + ",\"ended_at_ms\":" + (started + 60000)
                + ",\"active_ms\":60000,\"swings\":" + swings
                + ",\"heart_avg\":128,\"score_us\":" + us
                + ",\"score_opponent\":" + opponent + "}";
    }

    private static File temporaryDirectory(String suffix) {
        File dir = new File(System.getProperty("java.io.tmpdir"),
                "picklewatch-pending-test-" + suffix + "-" + System.nanoTime());
        if (!dir.mkdirs()) throw new AssertionError("无法创建测试目录");
        return dir;
    }

    private static void write(File dir, String name, String content) throws Exception {
        OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(new File(dir, name)), "UTF-8");
        try { writer.write(content); } finally { writer.close(); }
    }

    private static void deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }
}
