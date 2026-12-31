package com.iamzz.picklewatch.phone.core;

/** The protocol has HR summaries only, never timestamped samples. */
public final class HealthWorkout {
    public final String clientId, notes;
    public final long start, end;
    public final double calories;

    public HealthWorkout(SessionSummary s) {
        clientId = "picklewatch:" + s.id;
        start = s.startedAtMs;
        end = s.endedAtMs;
        notes = "比分 " + s.scoreUs + ":" + s.scoreOpponent + " · 挥拍 " + s.swings
                + "（正手 " + s.forehand + "，反手 " + s.backhand + "，发球 " + s.serve
                + "，其他 " + s.other + "） · 活动 " + s.activeMs / 1000 + " 秒";
        // The validated MET estimate is gross energy, not net active energy.
        double kcal = s.estimatedCaloriesKcal;
        calories = kcal > 0 && kcal <= 100000 && s.activeMs > 0 ? kcal * 1000 : 0;
    }
}
