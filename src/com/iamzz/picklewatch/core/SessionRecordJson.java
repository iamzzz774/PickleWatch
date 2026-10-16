package com.iamzz.picklewatch.core;

import java.util.List;
import java.util.Locale;

/** Pure-Java serializer for the compact summary transferred to the phone. */
public final class SessionRecordJson {
    private SessionRecordJson() {
    }

    public static String build(
            String sessionId,
            long startedEpochMs,
            long endedEpochMs,
            SessionMetrics.Snapshot snapshot,
            boolean rightHanded) {
        if (sessionId == null || snapshot == null) {
            throw new IllegalArgumentException("sessionId/snapshot must not be null");
        }
        StringBuilder json = new StringBuilder(2048 + snapshot.swingEvents.size() * 112);
        json.append("{\"id\":\"").append(escape(sessionId)).append("\"")
                .append(",\"started_at_ms\":").append(startedEpochMs)
                .append(",\"ended_at_ms\":").append(endedEpochMs)
                .append(",\"active_ms\":").append(snapshot.activeDurationMs)
                .append(",\"swings\":").append(snapshot.swingCount)
                .append(",\"cadence_per_min\":");
        appendFixed(json, snapshot.activeDurationMs == 0L ? 0.0
                : snapshot.swingCount * 60000.0 / snapshot.activeDurationMs, 2);
        json.append(",\"intensity_avg\":");
        appendFixed(json, snapshot.swingCount == 0 ? 0.0
                : snapshot.intensityTotal / snapshot.swingCount, 2);
        json.append(",\"intensity_max\":");
        appendFixed(json, snapshot.maxIntensity, 2);
        json.append(",\"estimated_speed_avg_kmh\":");
        appendFixed(json, snapshot.swingCount == 0 ? 0.0
                : snapshot.estimatedSpeedTotalKmh / snapshot.swingCount, 2);
        json.append(",\"estimated_speed_max_kmh\":");
        appendFixed(json, snapshot.maxEstimatedSpeedKmh, 2);
        json.append(",\"speed_estimated\":true")
                .append(",\"speed_source\":\"wrist_gyroscope_peak_window_effective_radius\"")
                .append(",\"speed_effective_radius_m\":");
        appendFixed(json, SessionMetrics.ESTIMATED_RACKET_RADIUS_M, 2);
        json.append(",\"forehand\":").append(snapshot.forehandCount)
                .append(",\"backhand\":").append(snapshot.backhandCount)
                .append(",\"serve\":").append(snapshot.serveCount)
                .append(",\"other\":").append(snapshot.otherCount)
                .append(",\"heart_current\":").append(snapshot.currentHeartRate)
                .append(",\"heart_avg\":")
                .append(snapshot.heartRateSamples == 0 ? 0
                        : (int) Math.round(snapshot.heartRateTotal
                                / (double) snapshot.heartRateSamples))
                .append(",\"heart_max\":").append(snapshot.maxHeartRate)
                .append(",\"score_us\":").append(snapshot.myScore)
                .append(",\"score_opponent\":").append(snapshot.opponentScore)
                .append(",\"rally_count\":").append(snapshot.rallyCount)
                .append(",\"current_rally_swings\":")
                .append(snapshot.currentRallySwingCount)
                .append(",\"longest_rally_swings\":")
                .append(snapshot.longestRallySwingCount)
                .append(",\"rally_gap_ms\":").append(SessionMetrics.RALLY_GAP_MS)
                .append(",\"rally_inference_experimental\":true")
                .append(",\"rally_inference_source\":\"wrist_motion_only\"")
                .append(",\"weight_kg\":").append(snapshot.bodyWeightKg)
                .append(",\"estimated_calories_kcal\":");
        appendFixed(json, SessionMetrics.estimateCalories(
                snapshot.activeDurationMs, snapshot.bodyWeightKg), 2);
        json.append(",\"calorie_met\":");
        appendFixed(json, SessionMetrics.PICKLEBALL_MET, 1);
        json.append(",\"calories_estimated\":true")
                .append(",\"handedness\":\"")
                .append(rightHanded ? "right" : "left").append("\"")
                .append(",\"classification_experimental\":true");
        if (hasConsistentSwingEventPrefix(snapshot)) {
            json.append(",\"swing_events\":");
            appendSwingEvents(json, snapshot.swingEvents);
            json.append(",\"swing_events_truncated\":")
                    .append(snapshot.swingEventsTruncated);
        }
        json.append(",\"json\":\"").append(escape(sessionId)).append(".json\"}");
        return json.toString();
    }

    private static boolean hasConsistentSwingEventPrefix(SessionMetrics.Snapshot snapshot) {
        if (!snapshot.swingEventsTruncated) {
            return snapshot.swingEvents.size() == snapshot.swingCount;
        }
        return snapshot.swingEvents.size() == SessionMetrics.MAX_SWING_EVENTS
                && snapshot.swingCount > SessionMetrics.MAX_SWING_EVENTS;
    }

    private static void appendSwingEvents(
            StringBuilder json, List<SessionMetrics.SwingEvent> events) {
        json.append('[');
        for (int index = 0; index < events.size(); index++) {
            if (index > 0) json.append(',');
            SessionMetrics.SwingEvent event = events.get(index);
            json.append("{\"active_offset_ms\":").append(event.activeOffsetMs)
                    .append(",\"classification\":\"")
                    .append(event.classification).append("\"")
                    .append(",\"intensity\":");
            appendFixed(json, event.intensity, 2);
            json.append(",\"estimated_speed_kmh\":");
            appendFixed(json, event.estimatedSpeedKmh, 2);
            json.append(",\"rally\":").append(event.rallyNumber).append('}');
        }
        json.append(']');
    }

    private static void appendFixed(StringBuilder target, double value, int digits) {
        target.append(String.format(Locale.US, "%." + digits + "f", value));
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
