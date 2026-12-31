package com.iamzz.picklewatch.phone.core;

import com.iamzz.picklewatch.core.SessionMetrics;
import com.iamzz.picklewatch.core.SessionRecordJson;
import com.iamzz.picklewatch.core.SwingDetector;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

public final class PhoneCoreTest {
    private static final long NOW_MS = 1_800_000_000_000L;

    public static void runAll() {
        archiveRoundTrip();
        estimatesCaloriesFromPhoneWeight();
        parsesStrictJson();
        validatesCompleteSummaryAndRanges();
        validatesOptionalSwingEventsStrictly();
        acceptsWatchGeneratedSwingEventJson();
        analyzesSwingEventHalvesAndPeakSafely();
        rejectsSemanticConstantAndDerivedMetricChanges();
        rejectsUnsafeIdsAndRawFields();
        storesIdempotentlyAndListsChronologically();
        enforcesStorageQuotasConflictsAndHistoryCap();
        formatsDatesDurationsAndMissingHeartRate();
        groupsSessionsByLocalDayAndAggregates();
        deletesOnlySafeRequestedRecord();
        correctsScoresWithoutChangingSyncPayload();
    }

    private static void archiveRoundTrip() {
        File dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("local-archive").toFile();
            SessionRepository src = new SessionRepository(new File(dir,"source"));
            SessionRepository dest = new SessionRepository(new File(dir,"dest"));
            File zip = new File(dir,"test.zip");
            assertEquals(0, LocalArchive.write(zip,src,NOW_MS), "empty export");
            SessionSummary s = SessionValidator.parseAndValidate(validJsonWithEvents("edited"), NOW_MS);
            src.store(s); src.updateScores(s,0,12,NOW_MS);
            src.store(SessionValidator.parseAndValidate(validJson("other",2), NOW_MS));
            File damaged = new File(dir,"source/synced_sessions/legacy.json");
            java.nio.file.Files.write(damaged.toPath(), new byte[]{123});
            assertEquals(2, LocalArchive.write(zip,src,NOW_MS), "valid sessions despite invalid file");
            assertEquals(1, LocalArchive.export(zip,src,NOW_MS).skipped, "report skipped count");
            assertTrue(damaged.isFile(), "keep unreadable originals");
            assertTrue(LocalArchive.merge(zip,dest,NOW_MS).contains("新增 2"), "restore");
            SessionSummary restored = dest.find(s.id,NOW_MS);
            assertEquals(s.rawJson,restored.rawJson,"original swings and metrics");
            assertEquals(0,restored.scoreUs,"zero edit");
            assertEquals(12,restored.scoreOpponent,"edit");
            dest.updateScores(restored,9,11,NOW_MS);
            assertTrue(LocalArchive.merge(zip,dest,NOW_MS).contains("已有 2"), "dedupe");
            assertEquals(9,dest.find(s.id,NOW_MS).scoreUs,"preserve local change");
            SessionRepository fresh = new SessionRepository(new File(dir,"fresh"));
            try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(zip,"rw")) { f.setLength(f.length()-18); }
            try { LocalArchive.merge(zip,fresh,NOW_MS); throw new AssertionError("truncated ZIP"); }
            catch (IOException expected) { assertEquals(0,fresh.list(NOW_MS).size(),"no partial restore"); }
            System.out.println("PASS local ZIP: unreadable file skipped and retained, CRC, empty, round trip, scores, swings, duplicate, truncated");
        } catch (Exception e) { throw new AssertionError(e); }
        finally { if (dir != null) deleteRecursively(dir); }
    }

    private static void correctsScoresWithoutChangingSyncPayload() {
        try {
            File root = java.nio.file.Files.createTempDirectory("picklewatch-score-test").toFile();
            File original = new File(root, "synced_sessions/edit.json");
            File correction = new File(root, "synced_sessions/edit.score");
            try {
                SessionSummary session = SessionValidator.parseAndValidate(validJson("edit", 2), NOW_MS);
                SessionRepository repository = new SessionRepository(root);
                assertEquals(SessionRepository.StoreResult.STORED, repository.store(session), "initial sync");
                byte[] bytes = java.nio.file.Files.readAllBytes(original.toPath());
                SessionSummary updated = repository.updateScores(session, 0, 12, NOW_MS);
                assertEquals(0, updated.scoreUs, "zero allowed");
                assertEquals(12, updated.scoreOpponent, "opponent corrected");
                assertEquals(session.activeMs, updated.activeMs, "duration retained");
                assertEquals(session.swings, updated.swings, "swings retained");
                assertEquals(session.rawJson, updated.rawJson, "raw JSON retained");
                assertTrue(java.util.Arrays.equals(bytes, java.nio.file.Files.readAllBytes(original.toPath())), "sync bytes unchanged");
                repository = new SessionRepository(root);
                assertEquals(12, repository.listNewest(NOW_MS, 1).sessions.get(0).scoreOpponent, "history reload uses edit");
                assertEquals(12, repository.find("edit", NOW_MS).scoreOpponent, "detail reload uses edit");
                assertEquals(SessionRepository.StoreResult.ALREADY_EXISTS, repository.store(session), "duplicate sync does not conflict");
                assertEquals(null, repository.updateScores(session, 5, 6, NOW_MS), "stale edit rejected");
                try {
                    repository.updateScores(updated, -1, 10_001, NOW_MS);
                    throw new AssertionError("invalid scores accepted");
                } catch (IllegalArgumentException expected) { }
                assertEquals(10000, repository.updateScores(updated, 10_000, 0, NOW_MS).scoreUs, "re-edit replaces sidecar");
                assertEquals(10000, repository.find("edit", NOW_MS).scoreUs, "replacement persists");
                assertTrue(repository.delete("edit"), "delete removes session");
                assertFalse(correction.exists(), "delete removes edit");
                assertEquals(null, repository.updateScores(updated, 2, 3, NOW_MS), "deleted session never recreated by edit");
                repository.store(session);
                assertEquals(session.scoreOpponent, repository.find("edit", NOW_MS).scoreOpponent, "fresh sync has original score");
            } finally {
                correction.delete();
                original.delete();
                original.getParentFile().delete();
                root.delete();
            }
        } catch (IOException | SessionValidator.ValidationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void estimatesCaloriesFromPhoneWeight() {
        assertNear(441.0, PhoneCalorieEstimator.estimate(60L * 60_000L, 70), 0.001,
                "手机端应按本地体重和活跃时长估算热量");
        assertNear(0.0, PhoneCalorieEstimator.estimate(0L, 70), 0.001,
                "零活跃时长热量必须为零");
        assertNear(252.0, PhoneCalorieEstimator.estimate(60L * 60_000L, 20), 0.001,
                "手机端体重必须限制到最小 40 kg");
    }

    private static void parsesStrictJson() {
        try {
            Map<String, Object> parsed = MiniJson.parseObject(
                    "{\"name\":\"匹克球\\u8bb0\\u5f55\",\"ok\":true,\"value\":1.25}");
            assertEquals("匹克球记录", parsed.get("name"), "应解析 UTF-8 和 Unicode 转义");
            assertEquals(Boolean.TRUE, parsed.get("ok"), "应解析布尔值");
        } catch (MiniJson.JsonException exception) {
            throw new AssertionError(exception);
        }
        assertJsonRejected("{\"id\":1,\"id\":2}", "重复字段必须拒绝");
        assertJsonRejected("{\"id\":1} trailing", "尾随内容必须拒绝");
        assertJsonRejected("{\"id\":\"line\nbreak\"}", "字符串控制字符必须拒绝");
    }

    private static void validatesCompleteSummaryAndRanges() {
        try {
            SessionSummary summary =
                    SessionValidator.parseAndValidate(validJson("session-001", 2), NOW_MS);
            assertEquals("session-001", summary.id, "会话 id 应保留");
            assertEquals(2, summary.swings, "挥拍数应解析");
            assertNear(7.35, summary.estimatedCaloriesKcal, 0.001, "热量应解析");
            assertNear(32.0, summary.averageEstimatedSpeedKmh, 0.001,
                    "平均估算挥拍速度应解析");
            assertNear(46.0, summary.maxEstimatedSpeedKmh, 0.001,
                    "最快估算挥拍速度应解析");
            SessionSummary peakWindow = SessionValidator.parseAndValidate(
                    validJson("session-peak", 2).replace(
                            "wrist_gyroscope_effective_radius",
                            "wrist_gyroscope_peak_window_effective_radius"), NOW_MS);
            assertNear(32.0, peakWindow.averageEstimatedSpeedKmh, 0.001,
                    "新版峰值窗口拍速来源应向后兼容解析");
            SessionSummary fusedBall = SessionValidator.parseAndValidate(
                    validJson("session-ball", 2)
                            .replace("wrist_gyroscope_effective_radius",
                                    "wrist_imu_fused_ball_speed")
                            .replace("\"rally_gap_ms\":8000", "\"rally_gap_ms\":5500")
                            .replace("wrist_motion_only", "wrist_motion_and_score"), NOW_MS);
            assertNear(32.0, fusedBall.averageEstimatedSpeedKmh, 0.001,
                    "新版融合球速与记分切回合来源应正常解析");
        } catch (SessionValidator.ValidationException exception) {
            throw new AssertionError(exception);
        }
        assertValidationRejected(
                validJson("session-001", 2).replace("\"heart_max\":120", "\"heart_max\":80"),
                "当前/平均心率高于最大值必须拒绝");
        assertValidationRejected(
                validJson("session-001", 2).replace("\"ended_at_ms\":1700000060000",
                        "\"ended_at_ms\":1699999999999"),
                "结束时间早于开始时间必须拒绝");
        assertValidationRejected(
                validJson("session-001", 2).replace("\"other\":0", "\"other\":1"),
                "分类计数与挥拍数不一致必须拒绝");
    }

    private static void validatesOptionalSwingEventsStrictly() {
        try {
            SessionSummary legacy = SessionValidator.parseAndValidate(
                    validJson("legacy", 2), NOW_MS);
            assertEquals(0, legacy.swingEvents.size(),
                    "无新字段的旧记录必须保持兼容");
            assertFalse(legacy.swingEventsTruncated,
                    "旧记录不得被误标为逐拍截断");

            SessionSummary summary = SessionValidator.parseAndValidate(
                    validJsonWithEvents("events"), NOW_MS);
            assertEquals(2, summary.swingEvents.size(), "应解析完整逐拍事件");
            assertEquals("left", summary.handedness, "左手记录必须通过校验并保留");
            assertEquals("backhand", summary.swingEvents.get(1).classification,
                    "逐拍分类应保留");
            try {
                summary.swingEvents.clear();
                throw new AssertionError("SessionSummary 逐拍列表必须不可变");
            } catch (UnsupportedOperationException expected) {
                // Expected.
            }
        } catch (SessionValidator.ValidationException exception) {
            throw new AssertionError(exception);
        }

        assertValidationRejected(withEventFields(validJson("bad-array", 2), "{}", false),
                "swing_events 必须是数组");
        assertValidationRejected(withEventFields(validJson("bad-object", 2), "[1,2]", false),
                "逐拍数组元素必须是对象");
        assertValidationRejected(validJsonWithEvents("extra-key").replace(
                "\"rally\":1}", "\"rally\":1,\"extra\":0}"),
                "逐拍对象必须拒绝额外键");
        assertValidationRejected(validJsonWithEvents("non-monotonic").replace(
                "\"active_offset_ms\":45000", "\"active_offset_ms\":500"),
                "逐拍活跃时间必须单调");
        assertValidationRejected(validJsonWithEvents("active-range").replace(
                "\"active_offset_ms\":45000", "\"active_offset_ms\":60001"),
                "逐拍时间不得超过 active_ms");
        assertValidationRejected(validJsonWithEvents("class-range").replace(
                "\"classification\":\"backhand\"", "\"classification\":\"serve\""),
                "逐拍分类只允许 forehand/backhand/other");
        assertValidationRejected(validJsonWithEvents("intensity-range").replace(
                "\"intensity\":50.0", "\"intensity\":100.1"),
                "逐拍强度必须限制范围");
        assertValidationRejected(validJsonWithEvents("speed-range").replace(
                "\"estimated_speed_kmh\":34.0", "\"estimated_speed_kmh\":160.1"),
                "逐拍拍速必须限制范围");
        assertValidationRejected(validJsonWithEvents("rally-range").replace(
                "\"rally\":1}", "\"rally\":0}"),
                "逐拍回合编号必须从 1 开始");
        assertValidationRejected(withEventFields(validJson("partial", 2),
                "[{\"active_offset_ms\":1000,\"classification\":\"other\","
                        + "\"intensity\":40,\"estimated_speed_kmh\":30,\"rally\":1}]",
                false), "未截断时逐拍数量必须与 swings 一致");
        assertValidationRejected(withEventFields(validJson("false-truncated", 2),
                "[]", true), "truncated=true 必须对应达到硬上限的前缀");
        assertValidationRejected(validJson("missing-pair", 2).replace(
                "\"classification_experimental\":true,",
                "\"classification_experimental\":true,\"swing_events\":[],"),
                "两个逐拍可选字段必须成对出现");
        assertValidationRejected(withEventFields(validJson("too-many", 2),
                repeatedEvents(SessionValidator.MAX_SWING_EVENTS + 1), true),
                "逐拍数组不得超过硬上限");
    }

    private static void analyzesSwingEventHalvesAndPeakSafely() {
        try {
            SessionSummary summary = SessionValidator.parseAndValidate(
                    validJsonWithEvents("analysis"), NOW_MS);
            PostMatchAnalysis.Result result = PostMatchAnalysis.analyze(
                    summary.swingEvents, summary.activeMs);
            assertNear(40.0, result.firstHalfAverageIntensity, 0.001,
                    "前半平均强度错误");
            assertNear(50.0, result.secondHalfAverageIntensity, 0.001,
                    "后半平均强度错误");
            assertNear(30.0, result.firstHalfAverageSpeedKmh, 0.001,
                    "前半平均拍速错误");
            assertNear(34.0, result.secondHalfAverageSpeedKmh, 0.001,
                    "后半平均拍速错误");
            assertEquals(45_000L, result.peakSwing.activeOffsetMs,
                    "峰值挥拍时间错误");

            PostMatchAnalysis.Result empty = PostMatchAnalysis.analyze(
                    java.util.Collections.<SwingEvent>emptyList(), 0L);
            assertNear(0.0, empty.firstHalfAverageIntensity, 0.0,
                    "空事件前半强度应为零");
            assertNear(0.0, empty.secondHalfAverageSpeedKmh, 0.0,
                    "空事件后半拍速应为零");
            assertEquals(null, empty.peakSwing, "空事件不得产生伪峰值");
        } catch (SessionValidator.ValidationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static void acceptsWatchGeneratedSwingEventJson() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.start(1_000L);
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 40.0, 2_000L, 30.0);
        metrics.addSwing(SwingDetector.SwingClass.BACKHAND, 50.0, 46_000L, 34.0);
        metrics.finish(61_000L);
        String json = SessionRecordJson.build(
                "watch-generated", 1_700_000_000_000L, 1_700_000_060_000L,
                metrics.snapshot(61_000L), false);
        try {
            SessionSummary parsed = SessionValidator.parseAndValidate(json, NOW_MS);
            assertEquals("left", parsed.handedness,
                    "手表序列化的真实左手字段必须通过手机校验");
            assertEquals(2, parsed.swingEvents.size(),
                    "手表序列化的逐拍事件必须通过手机校验");
        } catch (SessionValidator.ValidationException exception) {
            throw new AssertionError("手表生成的新 JSON 必须通过手机严格校验", exception);
        }
    }

    private static void rejectsSemanticConstantAndDerivedMetricChanges() {
        assertValidationRejected(
                validJson("semantic", 2).replace(
                        "\"rally_gap_ms\":8000", "\"rally_gap_ms\":7999"),
                "回合间隔必须精确为8000 ms");
        assertValidationRejected(
                validJson("semantic", 2).replace(
                        "\"calorie_met\":6.0", "\"calorie_met\":5.9"),
                "热量 MET 必须精确为 6.0");
        assertValidationRejected(
                validJson("semantic", 2).replace(
                        "\"estimated_calories_kcal\":7.35",
                        "\"estimated_calories_kcal\":7.41"),
                "热量与活跃时间和体重误差超过 0.05 必须拒绝");
        try {
            SessionValidator.parseAndValidate(
                    validJson("semantic", 2).replace(
                            "\"estimated_calories_kcal\":7.35",
                            "\"estimated_calories_kcal\":7.40"),
                    NOW_MS);
            SessionValidator.parseAndValidate(zeroSwingJson("zero"), NOW_MS);
        } catch (SessionValidator.ValidationException exception) {
            throw new AssertionError("0.05 热量舍入误差和语义一致的零挥拍应允许", exception);
        }
        assertValidationRejected(
                zeroSwingJson("zero-bad").replace(
                        "\"cadence_per_min\":0.0", "\"cadence_per_min\":0.1"),
                "零挥拍必须同时具有零节奏和零强度");
        assertValidationRejected(
                validJson("bad-cadence", 2).replace(
                        "\"cadence_per_min\":2.0", "\"cadence_per_min\":2.02"),
                "节奏与挥拍数和活跃时间偏差超过舍入误差必须拒绝");
    }

    private static void rejectsUnsafeIdsAndRawFields() {
        assertFalse(SessionRepository.isSafeSessionId("../escape"),
                "路径穿越 id 必须拒绝");
        assertFalse(SessionRepository.isSafeSessionId("/absolute"),
                "绝对路径 id 必须拒绝");
        assertFalse(SessionRepository.isSafeSessionId("a/b"),
                "路径分隔符必须拒绝");
        assertTrue(SessionRepository.isSafeSessionId("20260724-120000-001"),
                "手表生成的 id 应允许");

        assertValidationRejected(
                validJson("../escape", 2), "不安全 id 必须拒绝");
        assertValidationRejected(
                validJson("session-001", 2).replace(
                        "\"json\":\"session-001.json\"",
                        "\"sensor_samples\":[1,2],\"json\":\"session-001.json\""),
                "原始传感器字段不得进入汇总存储");
        assertValidationRejected(
                validJson("session-001", 2).replace(
                        "\"csv\":\"session-001.csv\"", "\"csv\":\"../raw.csv\""),
                "路径式 CSV 引用必须拒绝");
    }

    private static void storesIdempotentlyAndListsChronologically() {
        File root = new File(System.getProperty("java.io.tmpdir"),
                "picklewatch-phone-test-" + System.nanoTime());
        if (!root.mkdirs()) {
            throw new AssertionError("无法创建测试目录");
        }
        try {
            SessionRepository repository = new SessionRepository(root);
            SessionSummary older =
                    SessionValidator.parseAndValidate(validJson("older", 2), NOW_MS);
            SessionSummary newer = SessionValidator.parseAndValidate(
                    validJson("newer", 2)
                            .replace("1700000000000", "1700000100000")
                            .replace("1700000060000", "1700000160000"),
                    NOW_MS);
            assertEquals(SessionRepository.StoreResult.STORED,
                    repository.store(older), "首次存储应写入");
            assertEquals(SessionRepository.StoreResult.ALREADY_EXISTS,
                    repository.store(older), "相同 id 再次存储应幂等");
            SessionSummary conflicting = SessionValidator.parseAndValidate(
                    validJson("older", 2).replace("\"score_us\":11", "\"score_us\":10"),
                    NOW_MS);
            assertEquals(SessionRepository.StoreResult.CONFLICT,
                    repository.store(conflicting), "相同 ID 但 JSON 不同必须冲突");
            assertEquals(SessionRepository.StoreResult.STORED,
                    repository.store(newer), "第二条记录应写入");
            List<SessionSummary> sessions = repository.list(NOW_MS);
            assertEquals(2, sessions.size(), "应列出两条健康记录");
            assertEquals("newer", sessions.get(0).id, "记录应按结束时间倒序排列");
            assertEquals("older", sessions.get(1).id, "较早记录应排在后面");
            assertFalse(new File(root, "escape.json").exists(),
                    "存储不得写出私有会话目录");
        } catch (Exception exception) {
            throw new AssertionError(exception);
        } finally {
            deleteRecursively(root);
        }
    }

    private static void enforcesStorageQuotasConflictsAndHistoryCap() {
        File recordRoot = new File(System.getProperty("java.io.tmpdir"),
                "picklewatch-phone-record-quota-" + System.nanoTime());
        File byteRoot = new File(System.getProperty("java.io.tmpdir"),
                "picklewatch-phone-byte-quota-" + System.nanoTime());
        if (!recordRoot.mkdirs() || !byteRoot.mkdirs()) {
            throw new AssertionError("无法创建配额测试目录");
        }
        try {
            SessionRepository recordRepository =
                    new SessionRepository(recordRoot, 2, 10L * 1024L * 1024L);
            SessionSummary first = SessionValidator.parseAndValidate(
                    validJson("quota-1", 2), NOW_MS);
            SessionSummary second = SessionValidator.parseAndValidate(
                    validJson("quota-2", 2)
                            .replace("1700000000000", "1700000100000")
                            .replace("1700000060000", "1700000160000"),
                    NOW_MS);
            SessionSummary third = SessionValidator.parseAndValidate(
                    validJson("quota-3", 2), NOW_MS);
            assertEquals(SessionRepository.StoreResult.STORED,
                    recordRepository.store(first), "第一条配额记录应写入");
            assertEquals(SessionRepository.StoreResult.STORED,
                    recordRepository.store(second), "第二条配额记录应写入");
            assertEquals(SessionRepository.StoreResult.QUOTA_EXCEEDED,
                    recordRepository.store(third), "超过记录数配额必须拒绝");
            SessionRepository.HistorySnapshot snapshot =
                    recordRepository.listNewest(NOW_MS, 1);
            assertEquals(2, snapshot.totalCount, "快照应保留总记录数");
            assertEquals(1, snapshot.sessions.size(), "渲染快照应按上限截断");
            assertEquals("quota-2", snapshot.sessions.get(0).id,
                    "截断后必须保留最新记录");
            try {
                snapshot.sessions.clear();
                throw new AssertionError("历史结果必须不可变");
            } catch (UnsupportedOperationException expected) {
                // Expected.
            }

            long firstStoredBytes = validJson("bytes-1", 2)
                    .getBytes(StandardCharsets.UTF_8).length + 1L;
            SessionRepository byteRepository =
                    new SessionRepository(byteRoot, 10, firstStoredBytes);
            SessionSummary byteFirst = SessionValidator.parseAndValidate(
                    validJson("bytes-1", 2), NOW_MS);
            SessionSummary byteSecond = SessionValidator.parseAndValidate(
                    validJson("bytes-2", 2), NOW_MS);
            assertEquals(SessionRepository.StoreResult.STORED,
                    byteRepository.store(byteFirst), "恰好达到字节配额应写入");
            assertEquals(SessionRepository.StoreResult.QUOTA_EXCEEDED,
                    byteRepository.store(byteSecond), "超过 64 MiB 型字节配额必须拒绝");
        } catch (Exception exception) {
            throw new AssertionError(exception);
        } finally {
            deleteRecursively(recordRoot);
            deleteRecursively(byteRoot);
        }
    }

    private static void formatsDatesDurationsAndMissingHeartRate() {
        assertEquals("01:01", PhoneFormatter.formatDuration(61_000L),
                "分钟时长格式错误");
        assertEquals("1:01:01", PhoneFormatter.formatDuration(3_661_000L),
                "小时长格式错误");
        assertEquals("--", PhoneFormatter.heart(0), "缺失心率应显示占位符");
        assertEquals("2023年11月14日 22:13",
                PhoneFormatter.formatDate(1_700_000_000_000L, TimeZone.getTimeZone("UTC")),
                "日期格式应尊重时区");
    }


    private static void groupsSessionsByLocalDayAndAggregates() {
        try {
            SessionSummary first = SessionValidator.parseAndValidate(validJson("day-a", 2), NOW_MS);
            SessionSummary second = SessionValidator.parseAndValidate(
                    validJson("day-b", 2)
                            .replace("1700000000000", "1700003600000")
                            .replace("1700000060000", "1700003660000")
                            .replace("\"intensity_avg\":45.0", "\"intensity_avg\":55.0")
                            .replace("\"estimated_speed_avg_kmh\":32.0", "\"estimated_speed_avg_kmh\":42.0")
                            .replace("\"score_us\":11", "\"score_us\":7")
                            .replace("\"score_opponent\":8", "\"score_opponent\":11"),
                    NOW_MS);
            SessionSummary nextDay = SessionValidator.parseAndValidate(
                    validJson("day-c", 2)
                            .replace("1700000000000", "1700090000000")
                            .replace("1700000060000", "1700090060000"),
                    NOW_MS);
            java.util.ArrayList<SessionSummary> source = new java.util.ArrayList<SessionSummary>();
            source.add(nextDay); source.add(second); source.add(first);
            List<SessionDayGroup> days = SessionDayGroup.group(source, TimeZone.getTimeZone("UTC"));
            assertEquals(2, days.size(), "应按本地自然日分组");
            assertEquals(1, days.get(0).sessions.size(), "最新自然日应排在前面");
            assertEquals(2, days.get(1).sessions.size(), "同一天多局应合并分组");
            assertEquals(4, days.get(1).totalSwings, "日挥拍总数应累加");
            assertEquals(18, days.get(1).totalScoreUs, "当日我方总比分应累加");
            assertEquals(19, days.get(1).totalScoreOpponent, "当日对手总比分应累加");
            assertEquals(1, days.get(1).totalWins, "当日胜局数应按单局比分计算");
            assertEquals(1, days.get(1).totalLosses, "当日负局数应按单局比分计算");
            assertNear(50.0, days.get(1).averageIntensity, 0.001,
                    "日均强应按挥拍数加权");
            assertNear(37.0, days.get(1).averageEstimatedSpeedKmh, 0.001,
                    "日均拍速应按挥拍数加权");
            assertEquals("https://dav.jianguoyun.com/dav/PickleWatch/picklewatch-backup.zip",
                    WebDavEndpoint.normalizeHttps("https://dav.jianguoyun.com/dav/").toString(),
                    "WebDAV 目录地址应自动使用专属子目录和备份文件名");
            assertEquals("https://dav.jianguoyun.com/dav/PickleWatch/",
                    WebDavEndpoint.collectionToCreate(
                            "https://dav.jianguoyun.com/dav/").toString(),
                    "WebDAV 目录地址应返回待创建的专属子目录");
            assertEquals("https://dav.example.com/backup.zip",
                    WebDavEndpoint.normalizeHttps(
                            "https://dav.example.com/backup.zip").toString(),
                    "完整 WebDAV 文件地址不应被改写");
        } catch (SessionValidator.ValidationException exception) {
            throw new AssertionError(exception);
        } catch (java.io.IOException exception) {
            throw new AssertionError(exception);
        }
    }

    private static void deletesOnlySafeRequestedRecord() {
        File root = new File(System.getProperty("java.io.tmpdir"),
                "picklewatch-phone-delete-" + System.nanoTime());
        if (!root.mkdirs()) throw new AssertionError("无法创建删除测试目录");
        try {
            SessionRepository repository = new SessionRepository(root);
            SessionSummary first = SessionValidator.parseAndValidate(validJson("delete-a", 2), NOW_MS);
            SessionSummary second = SessionValidator.parseAndValidate(validJson("delete-b", 2), NOW_MS);
            repository.store(first); repository.store(second);
            assertFalse(repository.delete("../escape"), "不得删除不安全路径");
            assertTrue(repository.delete("delete-a"), "应删除指定记录");
            assertTrue(repository.delete("delete-a"), "重复删除应幂等成功");
            List<SessionSummary> remaining = repository.list(NOW_MS);
            assertEquals(1, remaining.size(), "只应保留未指定删除的记录");
            assertEquals("delete-b", remaining.get(0).id, "不得误删其他记录");
        } catch (Exception exception) {
            throw new AssertionError(exception);
        } finally { deleteRecursively(root); }
    }

    private static String validJson(String id, int swings) {
        return "{\"id\":\"" + id + "\","
                + "\"started_at_ms\":1700000000000,\"ended_at_ms\":1700000060000,"
                + "\"active_ms\":60000,\"swings\":" + swings + ","
                + "\"cadence_per_min\":2.0,\"intensity_avg\":45.0,"
                + "\"intensity_max\":70.0,"
                + "\"estimated_speed_avg_kmh\":32.0,"
                + "\"estimated_speed_max_kmh\":46.0,"
                + "\"speed_estimated\":true,"
                + "\"speed_source\":\"wrist_gyroscope_effective_radius\","
                + "\"speed_effective_radius_m\":0.75,"
                + "\"forehand\":1,\"backhand\":1,"
                + "\"serve\":0,\"other\":0,\"heart_current\":110,"
                + "\"heart_avg\":100,\"heart_max\":120,\"score_us\":11,"
                + "\"score_opponent\":8,\"rally_count\":1,"
                + "\"current_rally_swings\":2,\"longest_rally_swings\":2,"
                + "\"rally_gap_ms\":8000,\"rally_inference_experimental\":true,"
                + "\"rally_inference_source\":\"wrist_motion_only\",\"weight_kg\":70,"
                + "\"estimated_calories_kcal\":7.35,\"calorie_met\":6.0,"
                + "\"calories_estimated\":true,\"handedness\":\"right\","
                + "\"classification_experimental\":true,"
                + "\"csv\":\"" + id + ".csv\",\"json\":\"" + id + ".json\"}";
    }

    private static String validJsonWithEvents(String id) {
        String events = "[{\"active_offset_ms\":1000,"
                + "\"classification\":\"forehand\",\"intensity\":40.0,"
                + "\"estimated_speed_kmh\":30.0,\"rally\":1},"
                + "{\"active_offset_ms\":45000,\"classification\":\"backhand\","
                + "\"intensity\":50.0,\"estimated_speed_kmh\":34.0,\"rally\":1}]";
        return withEventFields(validJson(id, 2)
                .replace("\"handedness\":\"right\"", "\"handedness\":\"left\""),
                events, false);
    }

    private static String withEventFields(String json, String events, boolean truncated) {
        return json.replace("\"classification_experimental\":true,",
                "\"classification_experimental\":true,\"swing_events\":" + events
                        + ",\"swing_events_truncated\":" + truncated + ",");
    }

    private static String repeatedEvents(int count) {
        StringBuilder result = new StringBuilder("[");
        for (int index = 0; index < count; index++) {
            if (index > 0) result.append(',');
            result.append("{\"active_offset_ms\":").append(index)
                    .append(",\"classification\":\"other\",\"intensity\":1,")
                    .append("\"estimated_speed_kmh\":1,\"rally\":1}");
        }
        return result.append(']').toString();
    }

    private static String zeroSwingJson(String id) {
        return validJson(id, 2)
                .replace("\"swings\":2", "\"swings\":0")
                .replace("\"cadence_per_min\":2.0", "\"cadence_per_min\":0.0")
                .replace("\"intensity_avg\":45.0", "\"intensity_avg\":0.0")
                .replace("\"intensity_max\":70.0", "\"intensity_max\":0.0")
                .replace("\"estimated_speed_avg_kmh\":32.0",
                        "\"estimated_speed_avg_kmh\":0.0")
                .replace("\"estimated_speed_max_kmh\":46.0",
                        "\"estimated_speed_max_kmh\":0.0")
                .replace("\"forehand\":1", "\"forehand\":0")
                .replace("\"backhand\":1", "\"backhand\":0")
                .replace("\"rally_count\":1", "\"rally_count\":0")
                .replace("\"current_rally_swings\":2", "\"current_rally_swings\":0")
                .replace("\"longest_rally_swings\":2", "\"longest_rally_swings\":0");
    }

    private static void assertJsonRejected(String json, String message) {
        try {
            MiniJson.parseObject(json);
            throw new AssertionError(message);
        } catch (MiniJson.JsonException expected) {
            // Expected.
        }
    }

    private static void assertValidationRejected(String json, String message) {
        try {
            SessionValidator.parseAndValidate(json, NOW_MS);
            throw new AssertionError(message);
        } catch (SessionValidator.ValidationException expected) {
            // Expected.
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertFalse(boolean condition, String message) {
        assertTrue(!condition, message);
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + "（期望 " + expected + "，实际 " + actual + "）");
        }
    }

    private static void assertNear(
            double expected, double actual, double tolerance, String message) {
        if (Math.abs(expected - actual) > tolerance) {
            throw new AssertionError(message + "（期望 " + expected + "，实际 " + actual + "）");
        }
    }

    private static void deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        if (!file.delete() && file.exists()) {
            throw new AssertionError("无法清理测试文件：" + file);
        }
    }
}