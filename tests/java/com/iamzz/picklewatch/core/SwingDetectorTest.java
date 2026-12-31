package com.iamzz.picklewatch.core;

public final class SwingDetectorTest {
    public static void runAll() {
        ignoresOrdinaryLowMotion();
        countsOneSwingAndDebouncesBurst();
        rearmsAfterCooldownAndQuietSamples();
        classifiesRightHandedPatternsExperimentally();
        calibrationTracksRestingGravity();
        invalidSampleDoesNotPoisonDetector();
        capturesPostTriggerGyroscopePeak();
        integratesWindowGyroscopeToReduceOtherClassification();
    }

    private static SwingDetector freshDetector() {
        SwingDetector detector = new SwingDetector(SwingDetector.Config.rightHandedDefaults());
        for (int i = 0; i < 20; i++) {
            detector.addCalibrationSample(0.0f, 0.0f, 9.81f, 0.01f, 0.01f, 0.01f);
        }
        detector.finishCalibration();
        for (int i = 0; i < 12; i++) {
            detector.update(i * 20_000_000L, 0.0f, 0.0f, 9.81f, 0.01f, 0.01f, 0.01f);
        }
        return detector;
    }

    private static SwingDetector.Result completeSwing(
            SwingDetector detector, long startNs,
            float ax, float ay, float az, float gx, float gy, float gz) {
        SwingDetector.Result result = null;
        for (int i = 0; i <= 10; i++) {
            SwingDetector.Result sample = detector.update(startNs + i * 20_000_000L,
                    ax, ay, az, gx, gy, gz);
            if (sample.isSwing()) result = sample;
        }
        return result;
    }

    private static void ignoresOrdinaryLowMotion() {
        SwingDetector detector = freshDetector();
        int detected = 0;
        for (int i = 0; i < 200; i++) {
            float wobble = (i % 7 - 3) * 0.03f;
            SwingDetector.Result result = detector.update(
                    300_000_000L + i * 20_000_000L,
                    wobble, -wobble, 9.81f + wobble,
                    0.08f, -0.05f, 0.07f);
            if (result.isSwing()) {
                detected++;
            }
        }
        TestSupport.assertEquals(0, detected, "普通低幅动作不得计为挥拍");
        TestSupport.assertEquals(0, detector.getSwingCount(), "低幅动作后的计数应为零");
    }

    private static void countsOneSwingAndDebouncesBurst() {
        SwingDetector detector = freshDetector();
        long t = 400_000_000L;
        int detected = 0;
        for (int i = 0; i < 10; i++) {
            SwingDetector.Result result = detector.update(
                    t + i * 20_000_000L,
                    7.0f, 1.0f, 15.0f,
                    1.0f, 2.0f, -7.0f);
            if (result.isSwing()) {
                detected++;
                TestSupport.assertTrue(result.getIntensity() >= 1.0,
                        "挥拍强度必须为正数");
            }
        }
        TestSupport.assertEquals(1, detected, "同一动作的高幅样本必须去抖为一次");
        TestSupport.assertEquals(1, detector.getSwingCount(), "检测器计数必须同步");
    }

    private static void rearmsAfterCooldownAndQuietSamples() {
        SwingDetector detector = freshDetector();
        long first = 400_000_000L;
        SwingDetector.Result firstResult = completeSwing(detector, first,
                7.0f, 1.0f, 15.0f, 1.0f, 2.0f, -7.0f);
        TestSupport.assertTrue(firstResult.isSwing(), "首个完整峰值窗口应确认挥拍");
        for (int i = 1; i <= 35; i++) {
            detector.update(first + 200_000_000L + i * 20_000_000L,
                    0.0f, 0.0f, 9.81f, 0.02f, 0.01f, 0.01f);
        }
        SwingDetector.Result second = completeSwing(detector,
                first + 1_000_000_000L,
                8.0f, 1.0f, 15.0f,
                1.0f, 2.0f, 7.0f);
        TestSupport.assertTrue(second.isSwing(), "冷却且安静后必须重新武装");
        TestSupport.assertEquals(2, detector.getSwingCount(), "两次分离挥拍应计为两次");
    }

    private static void classifiesRightHandedPatternsExperimentally() {
        SwingDetector forehandDetector = freshDetector();
        SwingDetector.Result forehand = completeSwing(forehandDetector,
                500_000_000L, 8.0f, 1.0f, 15.0f, 1.0f, 2.0f, -7.0f);
        TestSupport.assertEquals(SwingDetector.SwingClass.FOREHAND, forehand.getSwingClass(),
                "右手负向 Z 角速度样本应启发式归为正手");

        SwingDetector backhandDetector = freshDetector();
        SwingDetector.Result backhand = completeSwing(backhandDetector,
                500_000_000L, 8.0f, 1.0f, 15.0f, 1.0f, 2.0f, 7.0f);
        TestSupport.assertEquals(SwingDetector.SwingClass.BACKHAND, backhand.getSwingClass(),
                "右手正向 Z 角速度样本应启发式归为反手");

        SwingDetector.Result xAxisMotion = completeSwing(freshDetector(),
                500_000_000L, 1.0f, 1.0f, 18.0f, 8.0f, 1.0f, 0.5f);
        TestSupport.assertEquals(SwingDetector.SwingClass.OTHER,
                xAxisMotion.getSwingClass(),
                "不可靠的发球动作不应再由传感器单独分类");

        SwingDetector.Result invertedXAxisMotion = completeSwing(freshDetector(),
                500_000_000L, 1.0f, 1.0f, -18.0f, -8.0f, 1.0f, 0.5f);
        TestSupport.assertEquals(SwingDetector.SwingClass.OTHER,
                invertedXAxisMotion.getSwingClass(),
                "翻转佩戴时也不应产生传感器发球分类");
    }

    private static void calibrationTracksRestingGravity() {
        SwingDetector detector = new SwingDetector(SwingDetector.Config.rightHandedDefaults());
        for (int i = 0; i < 50; i++) {
            detector.addCalibrationSample(0.1f, -0.1f, 9.65f, 0.03f, 0.02f, 0.01f);
        }
        detector.finishCalibration();
        TestSupport.assertNear(9.651, detector.getBaselineAcceleration(), 0.03,
                "校准应记录静止重力模长");
        TestSupport.assertTrue(detector.getBaselineGyroscope() < 0.05,
                "校准应记录较低的陀螺仪底噪");
    }

    private static void invalidSampleDoesNotPoisonDetector() {
        SwingDetector detector = freshDetector();
        SwingDetector.Result invalid = detector.update(
                400_000_000L,
                Float.NaN, 0.0f, 9.81f,
                0.0f, 0.0f, 0.0f);
        TestSupport.assertFalse(invalid.isSwing(), "无效传感器样本不得计为挥拍");

        SwingDetector.Result valid = completeSwing(detector,
                500_000_000L,
                8.0f, 1.0f, 15.0f,
                1.0f, 2.0f, -7.0f);
        TestSupport.assertTrue(valid.isSwing(), "无效样本后检测器仍应可用");
    }
    private static void capturesPostTriggerGyroscopePeak() {
        SwingDetector detector = freshDetector();
        long start = 500_000_000L;
        detector.update(start, 7.0f, 1.0f, 15.0f, 1.0f, 2.0f, -4.0f);
        detector.update(start + 60_000_000L,
                8.0f, 1.0f, 16.0f, 2.0f, 3.0f, -12.0f);
        SwingDetector.Result result = null;
        for (int i = 4; i <= 10; i++) {
            SwingDetector.Result sample = detector.update(start + i * 20_000_000L,
                    3.0f, 1.0f, 12.0f, 1.0f, 2.0f, -5.0f);
            if (sample.isSwing()) result = sample;
        }
        TestSupport.assertTrue(result.isSwing(), "峰值窗口结束后应确认挥拍");
        TestSupport.assertTrue(result.getFilteredGyroscope() > 12.0,
                "拍速应保留触发后的原始陀螺仪峰值而非阈值瞬间低通值");
        TestSupport.assertTrue(result.getIntensity() < 92.0,
                "实战8盘最大强度均接近99后，放缓曲线应给强挥拍保留量程");

        SwingDetector.Result zDominant = completeSwing(freshDetector(),
                900_000_000L, 8.0f, 1.0f, 15.0f, 10.0f, 1.0f, -5.5f);
        TestSupport.assertEquals(SwingDetector.SwingClass.FOREHAND,
                zDominant.getSwingClass(),
                "实战其他类达68%后，中等Z轴主导动作应可进入正反手分类");
    }

    private static void integratesWindowGyroscopeToReduceOtherClassification() {
        SwingDetector detector = freshDetector();
        long start = 500_000_000L;
        SwingDetector.Result result = null;
        for (int i = 0; i <= 10; i++) {
            float gx = (i == 3) ? 8.5f : 1.0f;
            float gz = (i == 3) ? -1.5f : -4.2f;
            SwingDetector.Result sample = detector.update(start + i * 20_000_000L,
                    7.0f, 1.0f, 15.0f, gx, 1.0f, gz);
            if (sample.isSwing()) result = sample;
        }
        TestSupport.assertTrue(result != null && result.isSwing(),
                "窗口积分场景应正常确认挥拍");
        TestSupport.assertEquals(SwingDetector.SwingClass.FOREHAND,
                result.getSwingClass(),
                "单帧 X 轴毛刺不应覆盖整窗 Z 轴角位移主导的正手分类");
    }

}
