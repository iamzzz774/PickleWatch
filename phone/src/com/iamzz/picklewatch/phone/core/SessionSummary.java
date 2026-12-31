package com.iamzz.picklewatch.phone.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable, validated phone-side representation of one watch summary. */
public final class SessionSummary {
    public final String id;
    public final long startedAtMs;
    public final long endedAtMs;
    public final long activeMs;
    public final int swings;
    public final double cadencePerMinute;
    public final double averageIntensity;
    public final double maxIntensity;
    public final double averageEstimatedSpeedKmh;
    public final double maxEstimatedSpeedKmh;
    public final int forehand;
    public final int backhand;
    public final int serve;
    public final int other;
    public final int heartCurrent;
    public final int heartAverage;
    public final int heartMax;
    public final int scoreUs;
    public final int scoreOpponent;
    public final int rallyCount;
    public final int currentRallySwings;
    public final int longestRallySwings;
    public final int weightKg;
    public final double estimatedCaloriesKcal;
    public final String handedness;
    public final List<SwingEvent> swingEvents;
    public final boolean swingEventsTruncated;
    public final String rawJson;

    SessionSummary withScores(int us, int opponent) {
        return new SessionSummary(id, startedAtMs, endedAtMs, activeMs, swings, cadencePerMinute,
                averageIntensity, maxIntensity, averageEstimatedSpeedKmh, maxEstimatedSpeedKmh,
                forehand, backhand, serve, other, heartCurrent, heartAverage, heartMax, us, opponent,
                rallyCount, currentRallySwings, longestRallySwings, weightKg, estimatedCaloriesKcal,
                handedness, swingEvents, swingEventsTruncated, rawJson);
    }

    SessionSummary(
            String id,
            long startedAtMs,
            long endedAtMs,
            long activeMs,
            int swings,
            double cadencePerMinute,
            double averageIntensity,
            double maxIntensity,
            double averageEstimatedSpeedKmh,
            double maxEstimatedSpeedKmh,
            int forehand,
            int backhand,
            int serve,
            int other,
            int heartCurrent,
            int heartAverage,
            int heartMax,
            int scoreUs,
            int scoreOpponent,
            int rallyCount,
            int currentRallySwings,
            int longestRallySwings,
            int weightKg,
            double estimatedCaloriesKcal,
            String handedness,
            List<SwingEvent> swingEvents,
            boolean swingEventsTruncated,
            String rawJson) {
        this.id = id;
        this.startedAtMs = startedAtMs;
        this.endedAtMs = endedAtMs;
        this.activeMs = activeMs;
        this.swings = swings;
        this.cadencePerMinute = cadencePerMinute;
        this.averageIntensity = averageIntensity;
        this.maxIntensity = maxIntensity;
        this.averageEstimatedSpeedKmh = averageEstimatedSpeedKmh;
        this.maxEstimatedSpeedKmh = maxEstimatedSpeedKmh;
        this.forehand = forehand;
        this.backhand = backhand;
        this.serve = serve;
        this.other = other;
        this.heartCurrent = heartCurrent;
        this.heartAverage = heartAverage;
        this.heartMax = heartMax;
        this.scoreUs = scoreUs;
        this.scoreOpponent = scoreOpponent;
        this.rallyCount = rallyCount;
        this.currentRallySwings = currentRallySwings;
        this.longestRallySwings = longestRallySwings;
        this.weightKg = weightKg;
        this.estimatedCaloriesKcal = estimatedCaloriesKcal;
        this.handedness = handedness;
        this.swingEvents = Collections.unmodifiableList(
                new ArrayList<SwingEvent>(swingEvents));
        this.swingEventsTruncated = swingEventsTruncated;
        this.rawJson = rawJson;
    }
}
