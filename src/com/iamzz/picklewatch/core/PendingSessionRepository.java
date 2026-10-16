package com.iamzz.picklewatch.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lists compact watch summaries that have not yet been acknowledged by the phone. */
public final class PendingSessionRepository {
    public static final class Record {
        public final String id;
        public final File file;
        public final long startedAtMs;
        public final long endedAtMs;
        public final long activeMs;
        public final int swings;
        public final int heartRateAverage;
        public final int scoreUs;
        public final int scoreOpponent;

        private Record(String id, File file, String json) {
            this.id = id;
            this.file = file;
            startedAtMs = longValue(json, "started_at_ms");
            endedAtMs = longValue(json, "ended_at_ms");
            activeMs = longValue(json, "active_ms");
            swings = intValue(json, "swings");
            heartRateAverage = intValue(json, "heart_avg");
            scoreUs = intValue(json, "score_us");
            scoreOpponent = intValue(json, "score_opponent");
        }
    }

    private PendingSessionRepository() { }

    public static List<Record> list(File sessionsDirectory) {
        ArrayList<Record> records = new ArrayList<Record>();
        if (sessionsDirectory == null || !sessionsDirectory.isDirectory()) return records;
        File[] files = sessionsDirectory.listFiles();
        if (files == null) return records;
        for (File file : files) {
            String name = file.getName();
            if (!file.isFile() || !name.endsWith(".json") || "index.json".equals(name)) continue;
            String id = name.substring(0, name.length() - 5);
            if (!isSafeSessionId(id)) continue;
            try {
                records.add(new Record(id, file, readUtf8(file)));
            } catch (IOException ignored) {
                // Keep a corrupt/incomplete file on disk; never delete data merely because listing failed.
            }
        }
        Collections.sort(records, new Comparator<Record>() {
            @Override
            public int compare(Record left, Record right) {
                long leftTime = left.startedAtMs > 0L ? left.startedAtMs : left.file.lastModified();
                long rightTime = right.startedAtMs > 0L ? right.startedAtMs : right.file.lastModified();
                return leftTime == rightTime ? right.id.compareTo(left.id)
                        : leftTime < rightTime ? 1 : -1;
            }
        });
        return records;
    }

    /** Deletes only the exact safe summary acknowledged by the phone. */
    public static boolean removeAcknowledged(File sessionsDirectory, String sessionId)
            throws IOException {
        return removeExact(sessionsDirectory, sessionId);
    }

    /** A batch ACK covers immutable bytes, not a later replacement sharing the same ID. */
    public static boolean removeAcknowledged(File sessionsDirectory, String sessionId, byte[] acknowledgedBytes)
            throws IOException {
        if (sessionsDirectory == null || !isSafeSessionId(sessionId) || acknowledgedBytes == null) return false;
        File file = new File(sessionsDirectory, sessionId + ".json");
        if (!sessionsDirectory.getCanonicalFile().equals(file.getCanonicalFile().getParentFile())) return false;
        if (!file.exists()) return true;
        byte[] current = PendingBatchSnapshot.read(file);
        if (!java.security.MessageDigest.isEqual(current, acknowledgedBytes)) return false;
        return file.delete();
    }

    /** Deletes one user-confirmed local summary, with the same canonical path guard. */
    public static boolean removeManually(File sessionsDirectory, String sessionId)
            throws IOException {
        return removeExact(sessionsDirectory, sessionId);
    }

    private static boolean removeExact(File sessionsDirectory, String sessionId)
            throws IOException {
        if (sessionsDirectory == null || !isSafeSessionId(sessionId)) return false;
        File summary = new File(sessionsDirectory, sessionId + ".json");
        File canonicalDirectory = sessionsDirectory.getCanonicalFile();
        File canonicalSummary = summary.getCanonicalFile();
        if (!canonicalDirectory.equals(canonicalSummary.getParentFile())) return false;
        return !canonicalSummary.exists() || canonicalSummary.delete();
    }

    public static boolean isSafeSessionId(String id) {
        return id != null && id.length() <= 64
                && id.matches("[A-Za-z0-9][A-Za-z0-9._-]*");
    }

    private static int intValue(String json, String key) {
        long value = longValue(json, key);
        return value < Integer.MIN_VALUE || value > Integer.MAX_VALUE ? 0 : (int) value;
    }

    private static long longValue(String json, String key) {
        Matcher matcher = Pattern.compile("\\\"" + Pattern.quote(key)
                + "\\\"\\s*:\\s*(-?[0-9]+)").matcher(json == null ? "" : json);
        if (!matcher.find()) return 0L;
        try { return Long.parseLong(matcher.group(1)); }
        catch (NumberFormatException ignored) { return 0L; }
    }

    private static String readUtf8(File file) throws IOException {
        StringBuilder output = new StringBuilder();
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), "UTF-8"));
        try {
            char[] buffer = new char[2048];
            int count;
            while ((count = reader.read(buffer)) != -1) output.append(buffer, 0, count);
        } finally {
            reader.close();
        }
        return output.toString();
    }
}
