package com.iamzz.picklewatch.phone.core;

import java.util.Collections;
import java.util.List;

/** Pure-Java post-match analysis over validated, pause-excluding swing events. */
public final class PostMatchAnalysis {
    public static final class Result {
        public final double firstHalfAverageIntensity;
        public final double secondHalfAverageIntensity;
        public final double firstHalfAverageSpeedKmh;
        public final double secondHalfAverageSpeedKmh;
        public final SwingEvent peakSwing;

        private Result(
                double firstHalfAverageIntensity,
                double secondHalfAverageIntensity,
                double firstHalfAverageSpeedKmh,
                double secondHalfAverageSpeedKmh,
                SwingEvent peakSwing) {
            this.firstHalfAverageIntensity = firstHalfAverageIntensity;
            this.secondHalfAverageIntensity = secondHalfAverageIntensity;
            this.firstHalfAverageSpeedKmh = firstHalfAverageSpeedKmh;
            this.secondHalfAverageSpeedKmh = secondHalfAverageSpeedKmh;
            this.peakSwing = peakSwing;
        }
    }

    private PostMatchAnalysis() {
    }

    public static Result analyze(List<SwingEvent> events, long activeMs) {
        List<SwingEvent> safeEvents = events == null
                ? Collections.<SwingEvent>emptyList() : events;
        long halfBoundaryMs = Math.max(0L, activeMs) / 2L;
        double firstIntensity = 0.0;
        double secondIntensity = 0.0;
        double firstSpeed = 0.0;
        double secondSpeed = 0.0;
        int firstCount = 0;
        int secondCount = 0;
        SwingEvent peak = null;
        for (SwingEvent event : safeEvents) {
            if (event == null) continue;
            if (event.activeOffsetMs < halfBoundaryMs) {
                firstIntensity += event.intensity;
                firstSpeed += event.estimatedSpeedKmh;
                firstCount++;
            } else {
                secondIntensity += event.intensity;
                secondSpeed += event.estimatedSpeedKmh;
                secondCount++;
            }
            if (peak == null || event.intensity > peak.intensity) peak = event;
        }
        return new Result(
                average(firstIntensity, firstCount),
                average(secondIntensity, secondCount),
                average(firstSpeed, firstCount),
                average(secondSpeed, secondCount),
                peak);
    }

    private static double average(double total, int count) {
        return count == 0 ? 0.0 : total / count;
    }
}
