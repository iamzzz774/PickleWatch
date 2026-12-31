package com.iamzz.picklewatch.phone.core;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Strict schema and range validation for summaries accepted by POST /sync. */
public final class SessionValidator {
    public static final int MAX_SWING_EVENTS = 512;
    private static final long EARLIEST_TIMESTAMP_MS = 1_577_836_800_000L; // 2020-01-01 UTC
    private static final long FUTURE_TOLERANCE_MS = 24L * 60L * 60L * 1000L;
    private static final long MAX_SESSION_WALL_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final int LEGACY_RALLY_GAP_MS = 8_000;
    private static final int EXPECTED_RALLY_GAP_MS = 5_500;
    private static final double EXPECTED_CALORIE_MET = 6.0;
    private static final double CALORIE_ROUNDING_TOLERANCE_KCAL = 0.05;
    private static final Set<String> ALLOWED_FIELDS = new HashSet<String>(Arrays.asList(
            "id", "started_at_ms", "ended_at_ms", "active_ms", "swings",
            "cadence_per_min", "intensity_avg", "intensity_max",
            "estimated_speed_avg_kmh", "estimated_speed_max_kmh",
            "speed_estimated", "speed_source", "speed_effective_radius_m",
            "forehand", "backhand", "serve", "other",
            "heart_current", "heart_avg", "heart_max",
            "score_us", "score_opponent",
            "rally_count", "current_rally_swings", "longest_rally_swings",
            "rally_gap_ms", "rally_inference_experimental", "rally_inference_source",
            "weight_kg", "estimated_calories_kcal", "calorie_met",
            "calories_estimated", "handedness", "classification_experimental",
            "swing_events", "swing_events_truncated",
            "csv", "json"));
    private static final Set<String> ALLOWED_SWING_EVENT_FIELDS =
            new HashSet<String>(Arrays.asList(
                    "active_offset_ms", "classification", "intensity",
                    "estimated_speed_kmh", "rally"));

    public static final class ValidationException extends Exception {
        private static final long serialVersionUID = 1L;

        public ValidationException(String message) {
            super(message);
        }
    }

    private SessionValidator() {
    }

    public static SessionSummary parseAndValidate(String json, long nowMs)
            throws ValidationException {
        final Map<String, Object> values;
        try {
            values = MiniJson.parseObject(json);
        } catch (MiniJson.JsonException exception) {
            throw new ValidationException(exception.getMessage());
        }
        for (String field : values.keySet()) {
            if (!ALLOWED_FIELDS.contains(field)) {
                throw new ValidationException("不支持的汇总字段：" + field);
            }
        }

        String id = requiredString(values, "id", 1, 64);
        if (!SessionRepository.isSafeSessionId(id)) {
            throw new ValidationException("会话 id 不安全");
        }
        long started = requiredLong(values, "started_at_ms");
        long ended = requiredLong(values, "ended_at_ms");
        long active = requiredLong(values, "active_ms");
        if (nowMs < EARLIEST_TIMESTAMP_MS) {
            nowMs = System.currentTimeMillis();
        }
        if (started < EARLIEST_TIMESTAMP_MS || started > nowMs + FUTURE_TOLERANCE_MS) {
            throw new ValidationException("开始时间超出允许范围");
        }
        if (ended < started || ended > nowMs + FUTURE_TOLERANCE_MS) {
            throw new ValidationException("结束时间超出允许范围");
        }
        long wallDuration = ended - started;
        if (wallDuration > MAX_SESSION_WALL_MS) {
            throw new ValidationException("会话持续时间超过七天");
        }
        if (active < 0L || active > wallDuration + 60_000L) {
            throw new ValidationException("活跃时间超出允许范围");
        }

        int swings = rangedInt(values, "swings", 0, 1_000_000);
        double cadence = rangedDouble(values, "cadence_per_min", 0.0, 10_000.0);
        double expectedCadence = active == 0L ? 0.0 : swings * 60_000.0 / active;
        if (Math.abs(cadence - expectedCadence) > 0.011) {
            throw new ValidationException("节奏与挥拍数、活跃时间不一致");
        }
        double averageIntensity = rangedDouble(values, "intensity_avg", 0.0, 100.0);
        double maxIntensity = rangedDouble(values, "intensity_max", 0.0, 100.0);
        if (swings == 0
                && (cadence != 0.0 || averageIntensity != 0.0 || maxIntensity != 0.0)) {
            throw new ValidationException(
                    "零挥拍会话的节奏、平均强度和最大强度必须为零");
        }
        if (averageIntensity > maxIntensity && swings > 0) {
            throw new ValidationException("平均强度不得高于最大强度");
        }
        boolean hasAnySpeedField = values.containsKey("estimated_speed_avg_kmh")
                || values.containsKey("estimated_speed_max_kmh")
                || values.containsKey("speed_estimated")
                || values.containsKey("speed_source")
                || values.containsKey("speed_effective_radius_m");
        double averageEstimatedSpeedKmh = 0.0;
        double maxEstimatedSpeedKmh = 0.0;
        if (hasAnySpeedField) {
            averageEstimatedSpeedKmh = rangedDouble(
                    values, "estimated_speed_avg_kmh", 0.0, 160.0);
            maxEstimatedSpeedKmh = rangedDouble(
                    values, "estimated_speed_max_kmh", 0.0, 160.0);
            requiredTrue(values, "speed_estimated");
            String speedSource = requiredString(values, "speed_source", 1, 80);
            if (!"wrist_gyroscope_effective_radius".equals(speedSource)
                    && !"wrist_gyroscope_peak_window_effective_radius".equals(speedSource)
                    && !"wrist_imu_fused_ball_speed".equals(speedSource)) {
                throw new ValidationException("球速估算来源无效");
            }
            if (requiredNumber(values, "speed_effective_radius_m")
                    .compareTo(BigDecimal.valueOf(0.75)) != 0) {
                throw new ValidationException("拍速估算有效半径必须为 0.75 m");
            }
            if (swings == 0
                    && (averageEstimatedSpeedKmh != 0.0 || maxEstimatedSpeedKmh != 0.0)) {
                throw new ValidationException("零挥拍会话的估算拍速必须为零");
            }
            if (averageEstimatedSpeedKmh > maxEstimatedSpeedKmh && swings > 0) {
                throw new ValidationException("平均估算拍速不得高于最快估算拍速");
            }
        }
        int forehand = rangedInt(values, "forehand", 0, 1_000_000);
        int backhand = rangedInt(values, "backhand", 0, 1_000_000);
        int serve = rangedInt(values, "serve", 0, 1_000_000);
        int other = rangedInt(values, "other", 0, 1_000_000);
        long classified = (long) forehand + backhand + serve + other;
        if (classified != swings) {
            throw new ValidationException("分类计数之和必须等于挥拍数");
        }

        int heartCurrent = rangedInt(values, "heart_current", 0, 260);
        int heartAverage = rangedInt(values, "heart_avg", 0, 260);
        int heartMax = rangedInt(values, "heart_max", 0, 260);
        if (heartMax == 0 && (heartCurrent != 0 || heartAverage != 0)
                || heartMax > 0 && (heartCurrent > heartMax || heartAverage > heartMax)) {
            throw new ValidationException("心率汇总关系无效");
        }
        int scoreUs = rangedInt(values, "score_us", 0, 10_000);
        int scoreOpponent = rangedInt(values, "score_opponent", 0, 10_000);
        int rallyCount = rangedInt(values, "rally_count", 0, swings);
        int currentRally = rangedInt(values, "current_rally_swings", 0, swings);
        int longestRally = rangedInt(values, "longest_rally_swings", 0, swings);
        if (swings == 0 && (rallyCount != 0 || currentRally != 0 || longestRally != 0)
                || swings > 0 && (rallyCount == 0 || currentRally == 0
                || longestRally < currentRally)) {
            throw new ValidationException("回合汇总关系无效");
        }
        long rallyGapMs = requiredLong(values, "rally_gap_ms");
        if (rallyGapMs != EXPECTED_RALLY_GAP_MS && rallyGapMs != LEGACY_RALLY_GAP_MS) {
            throw new ValidationException("回合间隔常量必须为 5500 ms 或 8000 ms");
        }
        String rallySource = requiredString(values, "rally_inference_source", 1, 64);
        if (!"wrist_motion_only".equals(rallySource)
                && !"wrist_motion_and_score".equals(rallySource)) {
            throw new ValidationException("回合推断来源无效");
        }
        int weight = rangedInt(values, "weight_kg", 40, 150);
        double calories = rangedDouble(
                values, "estimated_calories_kcal", 0.0, 100_000.0);
        if (requiredNumber(values, "calorie_met")
                .compareTo(BigDecimal.valueOf(EXPECTED_CALORIE_MET)) != 0) {
            throw new ValidationException("热量 MET 常量必须为 6.0");
        }
        double expectedCalories = EXPECTED_CALORIE_MET * 3.5 * weight / 200.0
                * (active / 60_000.0);
        if (Math.abs(calories - expectedCalories)
                > CALORIE_ROUNDING_TOLERANCE_KCAL + 1e-9) {
            throw new ValidationException("估算热量与活跃时间、体重不一致");
        }
        String handedness = requiredString(values, "handedness", 4, 5);
        if (!"right".equals(handedness) && !"left".equals(handedness)) {
            throw new ValidationException("左右手字段无效");
        }
        requiredTrue(values, "rally_inference_experimental");
        requiredTrue(values, "calories_estimated");
        requiredTrue(values, "classification_experimental");

        boolean hasSwingEvents = values.containsKey("swing_events");
        boolean hasSwingEventsTruncated = values.containsKey("swing_events_truncated");
        if (hasSwingEvents != hasSwingEventsTruncated) {
            throw new ValidationException("逐拍事件与截断标记必须成对出现");
        }
        List<SwingEvent> swingEvents = Collections.emptyList();
        boolean swingEventsTruncated = false;
        if (hasSwingEvents) {
            swingEvents = validateSwingEvents(
                    values.get("swing_events"), active, swings, rallyCount);
            Object truncatedValue = values.get("swing_events_truncated");
            if (!(truncatedValue instanceof Boolean)) {
                throw new ValidationException("逐拍截断标记必须是布尔值");
            }
            swingEventsTruncated = ((Boolean) truncatedValue).booleanValue();
            if (!swingEventsTruncated && swingEvents.size() != swings) {
                throw new ValidationException("未截断逐拍数量必须等于挥拍数");
            }
            if (swingEventsTruncated
                    && (swingEvents.size() != MAX_SWING_EVENTS
                    || swings <= MAX_SWING_EVENTS)) {
                throw new ValidationException("逐拍截断标记与数量不一致");
            }
        }

        optionalSafeFilename(values, "csv", id + ".csv");
        optionalSafeFilename(values, "json", id + ".json");

        return new SessionSummary(
                id, started, ended, active, swings, cadence, averageIntensity, maxIntensity,
                averageEstimatedSpeedKmh, maxEstimatedSpeedKmh,
                forehand, backhand, serve, other, heartCurrent, heartAverage, heartMax,
                scoreUs, scoreOpponent, rallyCount, currentRally, longestRally,
                weight, calories, handedness, swingEvents, swingEventsTruncated, json);
    }

    private static List<SwingEvent> validateSwingEvents(
            Object rawEvents, long activeMs, int swings, int rallyCount)
            throws ValidationException {
        if (!(rawEvents instanceof List)) {
            throw new ValidationException("swing_events 必须是数组");
        }
        List<?> values = (List<?>) rawEvents;
        if (values.size() > MAX_SWING_EVENTS || values.size() > swings) {
            throw new ValidationException("逐拍事件数量超出范围");
        }
        ArrayList<SwingEvent> events = new ArrayList<SwingEvent>(values.size());
        long previousOffsetMs = -1L;
        for (Object rawEvent : values) {
            if (!(rawEvent instanceof Map)) {
                throw new ValidationException("逐拍事件必须是对象");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> event = (Map<String, Object>) rawEvent;
            if (!event.keySet().equals(ALLOWED_SWING_EVENT_FIELDS)) {
                throw new ValidationException("逐拍事件字段必须精确匹配 schema");
            }
            long activeOffsetMs = requiredLong(event, "active_offset_ms");
            if (activeOffsetMs < 0L || activeOffsetMs > activeMs
                    || activeOffsetMs < previousOffsetMs) {
                throw new ValidationException("逐拍活跃时间无效或不单调");
            }
            String classification = requiredString(event, "classification", 5, 8);
            if (!"forehand".equals(classification)
                    && !"backhand".equals(classification)
                    && !"other".equals(classification)) {
                throw new ValidationException("逐拍分类无效");
            }
            double intensity = rangedDouble(event, "intensity", 0.0, 100.0);
            double speed = rangedDouble(
                    event, "estimated_speed_kmh", 0.0, 160.0);
            int rally = rangedInt(event, "rally", 1, rallyCount);
            events.add(new SwingEvent(
                    activeOffsetMs, classification, intensity, speed, rally));
            previousOffsetMs = activeOffsetMs;
        }
        return Collections.unmodifiableList(events);
    }

    private static String requiredString(
            Map<String, Object> values, String name, int minimum, int maximum)
            throws ValidationException {
        Object value = values.get(name);
        if (!(value instanceof String)) {
            throw new ValidationException("缺少或无效字段：" + name);
        }
        String text = (String) value;
        if (text.length() < minimum || text.length() > maximum) {
            throw new ValidationException("字段长度超出范围：" + name);
        }
        return text;
    }

    private static long requiredLong(Map<String, Object> values, String name)
            throws ValidationException {
        BigDecimal value = requiredNumber(values, name);
        try {
            return value.longValueExact();
        } catch (ArithmeticException exception) {
            throw new ValidationException("字段必须是整数：" + name);
        }
    }

    private static int rangedInt(
            Map<String, Object> values, String name, int minimum, int maximum)
            throws ValidationException {
        long value = requiredLong(values, name);
        if (value < minimum || value > maximum) {
            throw new ValidationException("字段超出范围：" + name);
        }
        return (int) value;
    }

    private static double rangedDouble(
            Map<String, Object> values, String name, double minimum, double maximum)
            throws ValidationException {
        double value = requiredNumber(values, name).doubleValue();
        if (Double.isNaN(value) || Double.isInfinite(value)
                || value < minimum || value > maximum) {
            throw new ValidationException("字段超出范围：" + name);
        }
        return value;
    }

    private static BigDecimal requiredNumber(Map<String, Object> values, String name)
            throws ValidationException {
        Object value = values.get(name);
        if (!(value instanceof BigDecimal)) {
            throw new ValidationException("缺少或无效字段：" + name);
        }
        return (BigDecimal) value;
    }

    private static void requiredTrue(Map<String, Object> values, String name)
            throws ValidationException {
        if (!Boolean.TRUE.equals(values.get(name))) {
            throw new ValidationException("字段必须明确标记为估算/实验性：" + name);
        }
    }

    private static void optionalSafeFilename(
            Map<String, Object> values, String name, String expected)
            throws ValidationException {
        if (!values.containsKey(name)) {
            return;
        }
        Object value = values.get(name);
        if (!(value instanceof String) || !expected.equals(value)) {
            throw new ValidationException("文件引用无效：" + name);
        }
    }

    private static void requiredExactString(
            Map<String, Object> values, String name, String expected)
            throws ValidationException {
        Object value = values.get(name);
        if (!(value instanceof String) || !expected.equals(value)) {
            throw new ValidationException("缺少或无效字段：" + name);
        }
    }
}
