package com.iamzz.picklewatch.phone.core;

/** Immutable phone-side representation of one validated swing event. */
public final class SwingEvent {
    public final long activeOffsetMs;
    public final String classification;
    public final double intensity;
    public final double estimatedSpeedKmh;
    public final int rallyNumber;

    SwingEvent(
            long activeOffsetMs,
            String classification,
            double intensity,
            double estimatedSpeedKmh,
            int rallyNumber) {
        this.activeOffsetMs = activeOffsetMs;
        this.classification = classification;
        this.intensity = intensity;
        this.estimatedSpeedKmh = estimatedSpeedKmh;
        this.rallyNumber = rallyNumber;
    }
}
