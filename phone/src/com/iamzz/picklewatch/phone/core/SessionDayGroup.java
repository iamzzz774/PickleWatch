package com.iamzz.picklewatch.phone.core;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/** Immutable local-calendar-day group with aggregate metrics for UI and sharing. */
public final class SessionDayGroup {
    public final long dayStartMs;
    public final List<SessionSummary> sessions;
    public final long totalActiveMs;
    public final int totalSwings;
    public final int totalScoreUs;
    public final int totalScoreOpponent;
    public final int totalWins;
    public final int totalLosses;
    public final double cadencePerMinute;
    public final double averageIntensity;
    public final double averageEstimatedSpeedKmh;
    public final double maxEstimatedSpeedKmh;
    public final int heartAverage;
    public final double totalCaloriesKcal;

    private SessionDayGroup(long dayStartMs, List<SessionSummary> sessions) {
        this(dayStartMs, sessions, -1);
    }

    private SessionDayGroup(long dayStartMs, List<SessionSummary> sessions, int phoneWeightKg) {
        this.dayStartMs = dayStartMs;
        this.sessions = Collections.unmodifiableList(new ArrayList<SessionSummary>(sessions));
        long active = 0L, heartWeight = 0L;
        int swings = 0;
        int scoreUs = 0, scoreOpponent = 0, wins = 0, losses = 0;
        double weightedIntensity = 0.0, weightedSpeed = 0.0;
        double maximumSpeed = 0.0, calories = 0.0, weightedHeart = 0.0;
        for (SessionSummary session : sessions) {
            active = saturatedAdd(active, Math.max(0L, session.activeMs));
            swings = saturatedIntAdd(swings, Math.max(0, session.swings));
            scoreUs = saturatedIntAdd(scoreUs, Math.max(0, session.scoreUs));
            scoreOpponent = saturatedIntAdd(scoreOpponent, Math.max(0, session.scoreOpponent));
            if (session.scoreUs > session.scoreOpponent) wins++;
            else if (session.scoreUs < session.scoreOpponent) losses++;
            weightedIntensity += session.averageIntensity * Math.max(0, session.swings);
            weightedSpeed += session.averageEstimatedSpeedKmh * Math.max(0, session.swings);
            maximumSpeed = Math.max(maximumSpeed, session.maxEstimatedSpeedKmh);
            calories += phoneWeightKg < 0
                    ? Math.max(0.0, session.estimatedCaloriesKcal)
                    : PhoneCalorieEstimator.estimate(session.activeMs, phoneWeightKg);
            if (session.heartAverage > 0 && session.activeMs > 0L) {
                weightedHeart += session.heartAverage * (double) session.activeMs;
                heartWeight = saturatedAdd(heartWeight, session.activeMs);
            }
        }
        totalActiveMs = active;
        totalSwings = swings;
        totalScoreUs = scoreUs;
        totalScoreOpponent = scoreOpponent;
        totalWins = wins;
        totalLosses = losses;
        cadencePerMinute = active == 0L ? 0.0 : swings * 60000.0 / active;
        averageIntensity = swings == 0 ? 0.0 : weightedIntensity / swings;
        averageEstimatedSpeedKmh = swings == 0 ? 0.0 : weightedSpeed / swings;
        maxEstimatedSpeedKmh = maximumSpeed;
        heartAverage = heartWeight == 0L ? 0 : (int) Math.round(weightedHeart / heartWeight);
        totalCaloriesKcal = calories;
    }

    /** Input order is preserved, so a newest-first history remains newest-first within each day. */
    public static List<SessionDayGroup> group(List<SessionSummary> sessions, TimeZone zone) {
        TimeZone safeZone = zone == null ? TimeZone.getDefault() : zone;
        LinkedHashMap<String, ArrayList<SessionSummary>> grouped =
                new LinkedHashMap<String, ArrayList<SessionSummary>>();
        LinkedHashMap<String, Long> starts = new LinkedHashMap<String, Long>();
        if (sessions != null) {
            for (SessionSummary session : sessions) {
                if (session == null) continue;
                Calendar calendar = Calendar.getInstance(safeZone);
                calendar.setTimeInMillis(session.startedAtMs);
                String key = calendar.get(Calendar.ERA) + ":" + calendar.get(Calendar.YEAR)
                        + ":" + calendar.get(Calendar.DAY_OF_YEAR);
                ArrayList<SessionSummary> day = grouped.get(key);
                if (day == null) {
                    day = new ArrayList<SessionSummary>();
                    grouped.put(key, day);
                    Calendar start = (Calendar) calendar.clone();
                    start.set(Calendar.HOUR_OF_DAY, 0);
                    start.set(Calendar.MINUTE, 0);
                    start.set(Calendar.SECOND, 0);
                    start.set(Calendar.MILLISECOND, 0);
                    starts.put(key, Long.valueOf(start.getTimeInMillis()));
                }
                day.add(session);
            }
        }
        ArrayList<SessionDayGroup> result = new ArrayList<SessionDayGroup>();
        for (Map.Entry<String, ArrayList<SessionSummary>> entry : grouped.entrySet()) {
            result.add(new SessionDayGroup(starts.get(entry.getKey()).longValue(), entry.getValue()));
        }
        return Collections.unmodifiableList(result);
    }

    private static long saturatedAdd(long left, long right) {
        return Long.MAX_VALUE - left < right ? Long.MAX_VALUE : left + right;
    }

    private static int saturatedIntAdd(int left, int right) {
        return Integer.MAX_VALUE - left < right ? Integer.MAX_VALUE : left + right;
    }
    public static List<SessionDayGroup> group(
            List<SessionSummary> sessions, TimeZone zone, int phoneWeightKg) {
        List<SessionDayGroup> original = group(sessions, zone);
        List<SessionDayGroup> result = new ArrayList<>();
        for (SessionDayGroup day : original) {
            result.add(new SessionDayGroup(day.dayStartMs, day.sessions, phoneWeightKg));
        }
        return Collections.unmodifiableList(result);
    }

}
