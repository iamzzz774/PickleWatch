package com.iamzz.picklewatch.core;

public final class SessionMetricsTest {
    public static void runAll() {
        TestSupport.assertFalse(SessionSavePolicy.shouldAutoSave(0, 0),
                "0:0 自动切局默认不保存");
        TestSupport.assertTrue(SessionSavePolicy.shouldAutoSave(1, 0),
                "有比分的自动切局应保存");
        TestSupport.assertTrue(SessionSavePolicy.shouldAutoSave(0, 1),
                "对方有比分的自动切局应保存");
        tracksOnlyActiveTimeAndCadence();
        aggregatesIntensityClassesAndHeartRate();
        parsesStandardAndVendorHeartRateEvents();
        rejectsUnconfirmedHeartRateSpikes();
        estimatesAndAggregatesRacketHeadSpeed();
        estimatesFusedBallExitSpeed();
        rejectsInvalidMeasurements();
        scoreCannotBecomeNegative();
        groupsSwingsIntoRallies();
        keepsFivePointFiveSecondBoundaryInCurrentRally();
        scoreIncrementStartsNewRallyOnNextSwing();
        handlesInvalidAndNonMonotonicRallyTimestamps();
        estimatesCaloriesUsingSixMet();
        rejectsInvalidWeights();
        restoresSnapshotWithoutLosingTotals();
        recordsImmutableSwingEventsOnActiveTimeline();
        truncatesSwingEventsAtHardLimit();
        restoresNewAndLegacySnapshotsCompatibly();
    }

    private static void tracksOnlyActiveTimeAndCadence() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.start(1_000L);
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 40.0);
        metrics.addSwing(SwingDetector.SwingClass.BACKHAND, 60.0);
        metrics.pause(31_000L);
        metrics.resume(61_000L);
        metrics.addSwing(SwingDetector.SwingClass.OTHER, 50.0);
        metrics.finish(91_000L);

        TestSupport.assertEquals(60_000L, metrics.getActiveDurationMs(120_000L),
                "暂停时间不得计入活跃时长");
        TestSupport.assertNear(3.0, metrics.getCadencePerMinute(120_000L), 0.001,
                "一分钟三次挥拍的节奏应为 3 次/分钟");
    }

    private static void aggregatesIntensityClassesAndHeartRate() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.start(0L);
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 20.0);
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 40.0);
        metrics.addSwing(SwingDetector.SwingClass.SERVE, 90.0);
        metrics.addHeartRate(80);
        metrics.addHeartRate(100);
        metrics.addHeartRate(120);

        TestSupport.assertEquals(3, metrics.getSwingCount(), "挥拍总数错误");
        TestSupport.assertEquals(2, metrics.getForehandCount(), "正手计数错误");
        TestSupport.assertEquals(0, metrics.getBackhandCount(), "反手计数错误");
        TestSupport.assertEquals(0, metrics.getServeCount(), "新记录不得产生发球分类");
        TestSupport.assertEquals(1, metrics.getOtherCount(), "旧发球枚举输入应安全归入其他");
        TestSupport.assertNear(50.0, metrics.getAverageIntensity(), 0.001, "平均强度错误");
        TestSupport.assertNear(90.0, metrics.getMaxIntensity(), 0.001, "最大强度错误");
        TestSupport.assertEquals(120, metrics.getCurrentHeartRate(), "当前心率错误");
        TestSupport.assertEquals(100, metrics.getAverageHeartRate(), "平均心率错误");
        TestSupport.assertEquals(120, metrics.getMaxHeartRate(), "最大心率错误");
    }

    private static void parsesStandardAndVendorHeartRateEvents() {
        TestSupport.assertEquals(128, HeartRateParser.extractStandard(new float[]{128.2f}),
                "标准心率事件应读取首个 BPM");
        TestSupport.assertEquals(136, HeartRateParser.extractVendorPpg(new float[]{43f, 136f, 95f}),
                "OPPO PPG_HRM 只能读取固定 BPM 槽，不能扫描其他厂商字段");
        TestSupport.assertEquals(145,
                HeartRateParser.extractVendorPpg(new float[]{43f, 145f, 219f}),
                "即使后续厂商字段看似心率，也必须读取固定 PPG BPM 槽");
        TestSupport.assertEquals(0, HeartRateParser.extractVendorPpg(new float[]{43f, 12f, 999f}),
                "无合理 BPM 的事件应被忽略");
        TestSupport.assertEquals(0, HeartRateParser.extractVendorPpg(new float[]{45f}),
                "OPPO 状态/质量码45不得误当低心率");
        TestSupport.assertEquals(0, HeartRateParser.extractStandard(new float[]{240f}),
                "传感器上限毛刺240不得污染峰值心率");
        TestSupport.assertEquals(0, HeartRateParser.extractStandard(null),
                "空事件不得生成心率");
    }

    private static void rejectsUnconfirmedHeartRateSpikes() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.addHeartRate(140);
        metrics.addHeartRate(206);
        TestSupport.assertEquals(140, metrics.getCurrentHeartRate(),
                "单次突跳心率不得立即污染当前值");
        TestSupport.assertEquals(140, metrics.getMaxHeartRate(),
                "单次突跳心率不得污染峰值");
        metrics.addHeartRate(204);
        TestSupport.assertEquals(204, metrics.getCurrentHeartRate(),
                "连续相近的高心率样本应确认真实变化");
        TestSupport.assertEquals(204, metrics.getMaxHeartRate(),
                "确认后的高心率应进入峰值");
    }

    private static void estimatesAndAggregatesRacketHeadSpeed() {
        TestSupport.assertNear(27.0,
                SessionMetrics.estimateRacketHeadSpeedKmh(10.0), 0.001,
                "10 rad/s 与 0.75 m 有效半径应估算为 27 km/h");
        SessionMetrics metrics = new SessionMetrics();
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 50.0, 1_000L, 27.0);
        metrics.addSwing(SwingDetector.SwingClass.BACKHAND, 60.0, 2_000L, 45.0);
        TestSupport.assertNear(36.0, metrics.getAverageEstimatedSpeedKmh(), 0.001,
                "平均估算挥拍速度错误");
        TestSupport.assertNear(45.0, metrics.getMaxEstimatedSpeedKmh(), 0.001,
                "最快估算挥拍速度错误");
        SessionMetrics restored = SessionMetrics.fromSnapshot(metrics.snapshot(2_000L));
        TestSupport.assertNear(36.0, restored.getAverageEstimatedSpeedKmh(), 0.001,
                "快照恢复不得丢失平均估算拍速");
        TestSupport.assertNear(45.0, restored.getMaxEstimatedSpeedKmh(), 0.001,
                "快照恢复不得丢失最快估算拍速");
    }

    private static void estimatesFusedBallExitSpeed() {
        double dinkOrVolley = SessionMetrics.estimateBallSpeedKmh(5.0, 10.15);
        TestSupport.assertNear(26.5734, dinkOrVolley, 0.05,
                "中等角速度与线性加速度融合应落在截击/过渡球速区间");
        double drive = SessionMetrics.estimateBallSpeedKmh(8.82, 23.09);
        TestSupport.assertNear(50.7956, drive, 0.05,
                "强抽球角速度与加速度融合应落在底线抽球球速区间");
        double linearPunch = SessionMetrics.estimateBallSpeedKmh(2.0, 18.0);
        TestSupport.assertTrue(linearPunch > 20.0,
                "锁腕平推（低角速度高加速度）不得被纯陀螺仪模型严重低估");
        TestSupport.assertNear(0.0, SessionMetrics.estimateBallSpeedKmh(Double.NaN, -5.0), 0.001,
                "无效或负输入应安全归零");
        TestSupport.assertNear(SessionMetrics.MAX_ESTIMATED_SPEED_KMH,
                SessionMetrics.estimateBallSpeedKmh(100.0, 200.0), 0.001,
                "极端输入不得突破球速上限");
    }

    private static void scoreCannotBecomeNegative() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.decrementMyScore();
        metrics.decrementOpponentScore();
        TestSupport.assertEquals(0, metrics.getMyScore(), "我方比分不能为负");
        TestSupport.assertEquals(0, metrics.getOpponentScore(), "对方比分不能为负");
        metrics.incrementMyScore();
        metrics.incrementOpponentScore();
        metrics.incrementOpponentScore();
        metrics.decrementOpponentScore();
        TestSupport.assertEquals(1, metrics.getMyScore(), "我方比分增量错误");
        TestSupport.assertEquals(1, metrics.getOpponentScore(), "对方比分增减错误");
    }

    private static void rejectsInvalidMeasurements() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.start(0L);
        metrics.addSwing(SwingDetector.SwingClass.OTHER, Double.NaN);
        metrics.addHeartRate(-1);
        metrics.addHeartRate(45);
        metrics.addHeartRate(240);
        metrics.addHeartRate(261);

        TestSupport.assertNear(0.0, metrics.getAverageIntensity(), 0.001,
                "无效强度不得污染汇总");
        TestSupport.assertEquals(0, metrics.getCurrentHeartRate(),
                "越界心率不得进入汇总");
    }

    private static void groupsSwingsIntoRallies() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 40.0, 1_000L);
        metrics.addSwing(SwingDetector.SwingClass.BACKHAND, 50.0, 3_500L);
        metrics.addSwing(SwingDetector.SwingClass.OTHER, 30.0, 9_001L);
        metrics.addSwing(SwingDetector.SwingClass.SERVE, 80.0, 10_000L);
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 45.0, 11_000L);

        TestSupport.assertEquals(2, metrics.getRallyCount(),
                "相邻挥拍间隔超过 5.5 秒时应开始新回合");
        TestSupport.assertEquals(3, metrics.getCurrentRallySwingCount(),
                "当前回合挥拍数错误");
        TestSupport.assertEquals(3, metrics.getLongestRallySwingCount(),
                "最长回合应记录最大挥拍数");
    }

    private static void keepsFivePointFiveSecondBoundaryInCurrentRally() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.addSwing(SwingDetector.SwingClass.OTHER, 10.0, 5_000L);
        metrics.addSwing(SwingDetector.SwingClass.OTHER, 10.0, 10_500L);
        TestSupport.assertEquals(1, metrics.getRallyCount(),
                "恰好 5.5 秒的边界仍应属于同一回合");
        TestSupport.assertEquals(2, metrics.getLongestRallySwingCount(),
                "5.5 秒边界内两次挥拍应形成长度二的回合");

        metrics.addSwing(SwingDetector.SwingClass.OTHER, 10.0, 16_001L);
        TestSupport.assertEquals(2, metrics.getRallyCount(),
                "比 5.5 秒多一毫秒必须开始新回合");
        TestSupport.assertEquals(1, metrics.getCurrentRallySwingCount(),
                "新回合应从一次挥拍开始");
    }

    private static void scoreIncrementStartsNewRallyOnNextSwing() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.incrementMyScore();
        TestSupport.assertEquals(0, metrics.getRallyCount(),
                "挥拍前记分不得凭空制造空回合");
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 40.0, 1_000L);
        metrics.addSwing(SwingDetector.SwingClass.BACKHAND, 45.0, 2_500L);
        metrics.incrementOpponentScore();
        metrics.incrementMyScore();
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 50.0, 4_000L);
        TestSupport.assertEquals(2, metrics.getRallyCount(),
                "记分后的下一次挥拍即使未超 5.5 秒也应开始新回合");
        TestSupport.assertEquals(1, metrics.getCurrentRallySwingCount(),
                "记分切回合后新回合应从一拍重新计数");
        TestSupport.assertEquals(2, metrics.getLongestRallySwingCount(),
                "切回合不得破坏此前最长回合统计");
    }

    private static void handlesInvalidAndNonMonotonicRallyTimestamps() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.addSwing(SwingDetector.SwingClass.OTHER, 10.0, 20_000L);
        metrics.addSwing(SwingDetector.SwingClass.OTHER, 10.0, -1L);
        metrics.addSwing(SwingDetector.SwingClass.OTHER, 10.0, 15_000L);

        TestSupport.assertEquals(1, metrics.getRallyCount(),
                "无效或倒退时间戳不得制造新回合");
        TestSupport.assertEquals(3, metrics.getCurrentRallySwingCount(),
                "时间戳异常不应丢失已检测挥拍");

        metrics.addSwing(SwingDetector.SwingClass.OTHER, 10.0, 23_001L);
        TestSupport.assertEquals(2, metrics.getRallyCount(),
                "倒退时间戳后应以安全的新基线继续分组");
        TestSupport.assertEquals(3, metrics.getLongestRallySwingCount(),
                "时间戳异常不得破坏已有最长回合");
    }

    private static void estimatesCaloriesUsingSixMet() {
        SessionMetrics metrics = new SessionMetrics(70);
        metrics.start(0L);
        metrics.finish(60L * 60L * 1000L);

        TestSupport.assertNear(441.0, metrics.getEstimatedCalories(4_000_000L), 0.001,
                "六 MET、70 kg、60 分钟应估算为 441 千卡");
        TestSupport.assertNear(441.0,
                SessionMetrics.estimateCalories(60L * 60L * 1000L, 70), 0.001,
                "静态热量公式应与会话结果一致");
        TestSupport.assertNear(0.0, SessionMetrics.estimateCalories(-1L, 70), 0.001,
                "负活跃时长不得产生热量");
    }

    private static void rejectsInvalidWeights() {
        TestSupport.assertEquals(40, SessionMetrics.sanitizeWeightKg(40),
                "最小体重边界应有效");
        TestSupport.assertEquals(150, SessionMetrics.sanitizeWeightKg(150),
                "最大体重边界应有效");
        TestSupport.assertEquals(SessionMetrics.DEFAULT_WEIGHT_KG,
                SessionMetrics.sanitizeWeightKg(39),
                "低于范围的体重应回退默认值");
        TestSupport.assertEquals(SessionMetrics.DEFAULT_WEIGHT_KG,
                SessionMetrics.sanitizeWeightKg(151),
                "高于范围的体重应回退默认值");

        SessionMetrics metrics = new SessionMetrics(Integer.MIN_VALUE);
        TestSupport.assertEquals(SessionMetrics.DEFAULT_WEIGHT_KG, metrics.getBodyWeightKg(),
                "会话不得保留非法体重");
    }

    private static void restoresSnapshotWithoutLosingTotals() {
        SessionMetrics metrics = new SessionMetrics(82);
        metrics.start(1_000L);
        metrics.addSwing(SwingDetector.SwingClass.BACKHAND, 70.0, 2_000L);
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 50.0, 3_000L);
        metrics.addHeartRate(88);
        metrics.incrementMyScore();
        metrics.pause(11_000L);

        SessionMetrics.Snapshot snapshot = metrics.snapshot(11_000L);
        SessionMetrics restored = SessionMetrics.fromSnapshot(snapshot);
        restored.resume(20_000L);
        restored.addSwing(SwingDetector.SwingClass.OTHER, 30.0, 12_001L);
        restored.finish(30_000L);

        TestSupport.assertEquals(20_000L, restored.getActiveDurationMs(40_000L),
                "恢复后活跃时长应累计");
        TestSupport.assertEquals(3, restored.getSwingCount(), "恢复后挥拍数应累计");
        TestSupport.assertEquals(1, restored.getMyScore(), "恢复后比分应保留");
        TestSupport.assertEquals(2, restored.getRallyCount(), "恢复后回合应继续分组");
        TestSupport.assertEquals(2, restored.getLongestRallySwingCount(),
                "恢复后最长回合应保留");
        TestSupport.assertEquals(82, restored.getBodyWeightKg(), "恢复后会话体重应保留");
        TestSupport.assertNear(
                SessionMetrics.estimateCalories(20_000L, 82),
                restored.getEstimatedCalories(40_000L),
                0.001,
                "恢复后热量估算应使用累计活跃时长和原会话体重");
        TestSupport.assertNear(50.0, restored.getAverageIntensity(), 0.001,
                "恢复后平均强度应保留原始总和");
    }

    private static void recordsImmutableSwingEventsOnActiveTimeline() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.start(1_000L);
        metrics.addSwing(SwingDetector.SwingClass.FOREHAND, 30.0, 1_500L, 24.0);
        metrics.pause(2_000L);
        metrics.resume(12_000L);
        metrics.addSwing(SwingDetector.SwingClass.SERVE, 70.0, 12_500L, 48.0);
        SessionMetrics.Snapshot snapshot = metrics.snapshot(13_000L);

        TestSupport.assertEquals(2, snapshot.swingEvents.size(), "应记录逐拍快照");
        SessionMetrics.SwingEvent first = snapshot.swingEvents.get(0);
        SessionMetrics.SwingEvent second = snapshot.swingEvents.get(1);
        TestSupport.assertEquals(500L, first.activeOffsetMs,
                "首拍偏移应从本局活跃时间起点计算");
        TestSupport.assertEquals(1_500L, second.activeOffsetMs,
                "暂停的十秒不得计入逐拍偏移");
        TestSupport.assertEquals("forehand", first.classification,
                "正手事件分类错误");
        TestSupport.assertEquals("other", second.classification,
                "遗留 SERVE 事件必须归入 other");
        TestSupport.assertEquals(1, first.rallyNumber, "首拍回合编号错误");
        TestSupport.assertEquals(2, second.rallyNumber,
                "墙钟间隔超过八秒时应保留现有的新回合语义");
        try {
            snapshot.swingEvents.clear();
            throw new AssertionError("逐拍事件快照必须不可变");
        } catch (UnsupportedOperationException expected) {
            // Expected.
        }
    }

    private static void truncatesSwingEventsAtHardLimit() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.start(0L);
        for (int index = 0; index < SessionMetrics.MAX_SWING_EVENTS + 1; index++) {
            metrics.addSwing(SwingDetector.SwingClass.OTHER, 25.0,
                    index, 30.0);
        }
        SessionMetrics.Snapshot snapshot = metrics.snapshot(
                SessionMetrics.MAX_SWING_EVENTS + 1L);
        TestSupport.assertEquals(SessionMetrics.MAX_SWING_EVENTS,
                snapshot.swingEvents.size(), "逐拍事件必须有硬上限");
        TestSupport.assertTrue(snapshot.swingEventsTruncated,
                "超过硬上限必须明确标记 truncated");
        TestSupport.assertEquals(SessionMetrics.MAX_SWING_EVENTS + 1,
                snapshot.swingCount, "截断逐拍事件不得影响汇总挥拍数");
    }

    private static void restoresNewAndLegacySnapshotsCompatibly() {
        SessionMetrics metrics = new SessionMetrics();
        metrics.start(100L);
        metrics.addSwing(SwingDetector.SwingClass.BACKHAND, 55.0, 600L, 42.0);
        SessionMetrics restored = SessionMetrics.fromSnapshot(metrics.snapshot(1_100L));
        TestSupport.assertEquals(1, restored.snapshot(1_100L).swingEvents.size(),
                "新版 Snapshot 恢复不得丢失逐拍事件");

        SessionMetrics.Snapshot legacy = new SessionMetrics.Snapshot(
                5_000L, 1, 1, 0, 0, 0, 40.0, 40.0,
                100, 100L, 1, 100, 2, 1);
        SessionMetrics legacyRestored = SessionMetrics.fromSnapshot(legacy);
        SessionMetrics.Snapshot legacyRoundTrip = legacyRestored.snapshot(5_000L);
        TestSupport.assertEquals(1, legacyRoundTrip.swingCount,
                "旧 Snapshot 的汇总必须保持兼容");
        TestSupport.assertEquals(0, legacyRoundTrip.swingEvents.size(),
                "旧 Snapshot 应安全恢复为空逐拍列表");
        TestSupport.assertFalse(legacyRoundTrip.swingEventsTruncated,
                "旧 Snapshot 不得被误标为截断");
    }
}
