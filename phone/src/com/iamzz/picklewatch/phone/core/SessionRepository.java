package com.iamzz.picklewatch.phone.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Quota-bounded private-file repository with atomic, conflict-aware insertion. */
public final class SessionRepository {
    public static final int MAX_SUMMARY_BYTES = 128 * 1024;
    public static final int MAX_RECORDS = 2_000;
    public static final long MAX_TOTAL_BYTES = 64L * 1024L * 1024L;
    // All repository instances in the app process share the same private directory.
    // A process-wide lock keeps BLE writes and UI deletes atomic.
    private static final Object PROCESS_LOCK = new Object();

    public enum StoreResult {
        STORED,
        ALREADY_EXISTS,
        CONFLICT,
        QUOTA_EXCEEDED
    }

    public static final class HistorySnapshot {
        public final int totalCount;
        public final List<SessionSummary> sessions;

        public HistorySnapshot(int totalCount, List<SessionSummary> sessions) {
            this.totalCount = totalCount;
            this.sessions = Collections.unmodifiableList(
                    new ArrayList<SessionSummary>(sessions));
        }
    }

    private final File directory;
    private final int maximumRecords;
    private final long maximumTotalBytes;

    public SessionRepository(File appFilesDirectory) {
        this(appFilesDirectory, MAX_RECORDS, MAX_TOTAL_BYTES);
    }

    SessionRepository(
            File appFilesDirectory, int maximumRecords, long maximumTotalBytes) {
        if (maximumRecords < 1 || maximumTotalBytes < 1L) {
            throw new IllegalArgumentException("repository quotas must be positive");
        }
        directory = new File(appFilesDirectory, "synced_sessions");
        this.maximumRecords = maximumRecords;
        this.maximumTotalBytes = maximumTotalBytes;
    }

    public static boolean isSafeSessionId(String id) {
        if (id == null || id.length() < 1 || id.length() > 64) {
            return false;
        }
        char first = id.charAt(0);
        if (!isAsciiLetterOrDigit(first)) {
            return false;
        }
        for (int index = 1; index < id.length(); index++) {
            char value = id.charAt(index);
            if (!isAsciiLetterOrDigit(value)
                    && value != '-' && value != '_' && value != '.') {
                return false;
            }
        }
        return !".".equals(id) && !"..".equals(id);
    }

    public StoreResult store(SessionSummary summary) throws IOException {
        synchronized (PROCESS_LOCK) { return storeLocked(summary); }
    }

    private StoreResult storeLocked(SessionSummary summary) throws IOException {
        if (summary == null || !isSafeSessionId(summary.id)) {
            throw new IOException("invalid session id");
        }
        byte[] bytes = summary.rawJson.getBytes(StandardCharsets.UTF_8);
        if (bytes.length == 0 || bytes.length > MAX_SUMMARY_BYTES) {
            throw new IOException("invalid summary size");
        }
        ensureDirectory();
        File target = resolve(summary.id + ".json");
        if (target.exists()) {
            return target.isFile() && fileEqualsStoredJson(target, bytes)
                    ? StoreResult.ALREADY_EXISTS : StoreResult.CONFLICT;
        }
        // An absent original starts a new record, never inheriting an orphaned edit.
        File correction = resolve(summary.id + ".score");
        if (correction.exists() && !correction.delete()) throw new IOException("无法清理旧比分");
        File temporary = resolve(summary.id + ".json.tmp");
        if (temporary.exists() && !temporary.delete()) {
            throw new IOException("无法清理未完成的会话文件");
        }
        long storedLength = bytes.length + 1L;
        Usage usage = usage();
        if (usage.records >= maximumRecords
                || usage.totalBytes > maximumTotalBytes - storedLength) {
            return StoreResult.QUOTA_EXCEEDED;
        }
        FileOutputStream fileOutput = new FileOutputStream(temporary, false);
        BufferedOutputStream output = new BufferedOutputStream(fileOutput);
        try {
            output.write(bytes);
            output.write('\n');
            output.flush();
            fileOutput.getFD().sync();
        } finally {
            output.close();
        }
        if (target.exists()) {
            deleteQuietly(temporary);
            return target.isFile() && fileEqualsStoredJson(target, bytes)
                    ? StoreResult.ALREADY_EXISTS : StoreResult.CONFLICT;
        }
        if (!temporary.renameTo(target)) {
            deleteQuietly(temporary);
            throw new IOException("无法原子保存会话");
        }
        return StoreResult.STORED;
    }

    /** Deletes exactly one validated private session file; missing is idempotent success. */
    public boolean delete(String sessionId) throws IOException {
        synchronized (PROCESS_LOCK) { return deleteLocked(sessionId); }
    }

    private boolean deleteLocked(String sessionId) throws IOException {
        if (!isSafeSessionId(sessionId)) return false;
        File target = resolve(sessionId + ".json");
        if (target.exists() && (!target.isFile() || !target.delete())) return false;
        deleteQuietly(resolve(sessionId + ".score"));
        return true;
    }

    // Snapshot names only: never hold the BLE store lock across a history scan.
    public List<String> healthIds() {
        List<String> ids = new ArrayList<>();
        String[] names = directory.list();
        if (names == null) return ids;
        for (String name : names) {
            if (!name.endsWith(".json")) continue;
            String id = name.substring(0, name.length() - 5);
            if (isSafeSessionId(id)) ids.add(id);
        }
        Collections.sort(ids);
        return ids;
    }

    public List<SessionSummary> list(long nowMs) {
        synchronized (PROCESS_LOCK) { return listLocked(nowMs); }
    }

    /** Reads one exact validated watch summary without trusting Intent-provided paths. */
    public SessionSummary find(String sessionId, long nowMs) {
        synchronized (PROCESS_LOCK) {
            if (!isSafeSessionId(sessionId)) return null;
            try {
                File file = resolve(sessionId + ".json");
                if (!file.isFile() || file.length() <= 0L
                        || file.length() > MAX_SUMMARY_BYTES + 1L) {
                    return null;
                }
                String json = readUtf8(file, MAX_SUMMARY_BYTES + 1).trim();
                SessionSummary summary = SessionValidator.parseAndValidate(json, nowMs);
                return sessionId.equals(summary.id) ? applyScoreCorrection(summary) : null;
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    /** Keep the synced bytes immutable for BLE retry/conflict detection. */
    public SessionSummary updateScores(SessionSummary expected, int us, int opponent, long nowMs)
            throws IOException {
        if (!validScore(us) || !validScore(opponent)) throw new IllegalArgumentException("invalid score");
        synchronized (PROCESS_LOCK) {
            SessionSummary current = expected == null ? null : find(expected.id, nowMs);
            if (current == null || !current.rawJson.equals(expected.rawJson)
                    || current.scoreUs != expected.scoreUs
                    || current.scoreOpponent != expected.scoreOpponent) return null;
            if (current.scoreUs == us && current.scoreOpponent == opponent) return current;
            File target = resolve(current.id + ".score");
            File pending = resolve(current.id + ".score.tmp");
            try {
                try (FileOutputStream output = new FileOutputStream(pending)) {
                    output.write(scoreDigest(current));
                    output.write((":" + us + ":" + opponent).getBytes(StandardCharsets.US_ASCII));
                    output.getFD().sync();
                }
                if (!pending.renameTo(target)) throw new IOException("无法保存比分");
            } finally {
                deleteQuietly(pending);
            }
            return current.withScores(us, opponent);
        }
    }

    private SessionSummary applyScoreCorrection(SessionSummary original) {
        try {
            File file = resolve(original.id + ".score");
            if (!file.isFile() || file.length() < 36 || file.length() > 44) return original;
            // Fixed 32-byte digest prefix binds the correction to the exact original record.
            byte[] bytes = readScoreBytes(file);
            if (bytes.length < 36 || !Arrays.equals(Arrays.copyOf(bytes, 32), scoreDigest(original))) return original;
            String tail = new String(bytes, 32, bytes.length - 32, StandardCharsets.US_ASCII);
            if (!tail.matches(":[0-9]{1,5}:[0-9]{1,5}")) return original;
            int separator = tail.indexOf(':', 1);
            int us = Integer.parseInt(tail.substring(1, separator));
            int opponent = Integer.parseInt(tail.substring(separator + 1));
            if (validScore(us) && validScore(opponent)) return original.withScores(us, opponent);
        } catch (IOException ignored) {
            // A missing or unreadable correction must not hide the original session.
        }
        return original;
    }

    private static byte[] readScoreBytes(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            int value;
            while (bytes.size() < 45 && (value = input.read()) != -1) bytes.write(value);
            return bytes.size() > 44 ? new byte[0] : bytes.toByteArray();
        }
    }

    private static byte[] scoreDigest(SessionSummary summary) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(summary.rawJson.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    // Never replace an existing session or its phone-side edits during import.
    StoreResult importNew(SessionSummary original, int us, int them, long now) throws IOException {
        synchronized (PROCESS_LOCK) {
            StoreResult result = storeLocked(original);
            if (result != StoreResult.STORED) return result;
            try {
                if ((us != original.scoreUs || them != original.scoreOpponent)
                        && updateScores(original, us, them, now) == null) throw new IOException();
                return result;
            } catch (IOException failure) {
                deleteLocked(original.id);
                throw failure;
            }
        }
    }

    static boolean validScore(int score) { return score >= 0 && score <= 10_000; }

    private List<SessionSummary> listLocked(long nowMs) {
        return listNewest(nowMs, Integer.MAX_VALUE).sessions;
    }

    public HistorySnapshot listNewest(long nowMs, int maximumToReturn) {
        synchronized (PROCESS_LOCK) { return listNewestLocked(nowMs, maximumToReturn); }
    }

    private HistorySnapshot listNewestLocked(long nowMs, int maximumToReturn) {
        if (maximumToReturn < 0) {
            throw new IllegalArgumentException("maximumToReturn must not be negative");
        }
        ArrayList<SessionSummary> result = new ArrayList<SessionSummary>();
        if (!directory.isDirectory()) {
            return new HistorySnapshot(0, result);
        }
        File[] files = directory.listFiles();
        if (files == null) {
            return new HistorySnapshot(0, result);
        }
        for (File file : files) {
            String name = file.getName();
            if (!file.isFile() || !name.endsWith(".json")
                    || name.length() <= ".json".length()
                    || file.length() <= 0 || file.length() > MAX_SUMMARY_BYTES + 1L) {
                continue;
            }
            try {
                String json = readUtf8(file, MAX_SUMMARY_BYTES + 1).trim();
                SessionSummary summary = SessionValidator.parseAndValidate(json, nowMs);
                if ((summary.id + ".json").equals(name)) {
                    result.add(applyScoreCorrection(summary));
                }
            } catch (Exception ignored) {
                // A damaged private file must not prevent the healthy history from loading.
            }
        }
        Collections.sort(result, new Comparator<SessionSummary>() {
            @Override
            public int compare(SessionSummary left, SessionSummary right) {
                if (left.endedAtMs == right.endedAtMs) {
                    return left.id.compareTo(right.id);
                }
                return left.endedAtMs < right.endedAtMs ? 1 : -1;
            }
        });
        int totalCount = result.size();
        if (result.size() > maximumToReturn) {
            result = new ArrayList<SessionSummary>(
                    result.subList(0, maximumToReturn));
        }
        return new HistorySnapshot(totalCount, result);
    }

    private void ensureDirectory() throws IOException {
        if ((!directory.exists() && !directory.mkdirs()) || !directory.isDirectory()) {
            throw new IOException("无法创建会话目录");
        }
    }

    private File resolve(String fileName) throws IOException {
        File canonicalDirectory = directory.getCanonicalFile();
        File candidate = new File(canonicalDirectory, fileName).getCanonicalFile();
        if (!canonicalDirectory.equals(candidate.getParentFile())) {
            throw new IOException("路径越界");
        }
        return candidate;
    }

    private Usage usage() {
        int records = 0;
        long totalBytes = 0L;
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (!file.isFile()) {
                    continue;
                }
                totalBytes = saturatedAdd(totalBytes, file.length());
                if (file.getName().endsWith(".json")) {
                    records++;
                }
            }
        }
        return new Usage(records, totalBytes);
    }

    private static boolean fileEqualsStoredJson(File file, byte[] expected) throws IOException {
        if (file.length() != expected.length + 1L) {
            return false;
        }
        BufferedInputStream input = new BufferedInputStream(new FileInputStream(file));
        try {
            for (byte expectedByte : expected) {
                if (input.read() != (expectedByte & 0xff)) {
                    return false;
                }
            }
            return input.read() == '\n' && input.read() == -1;
        } finally {
            input.close();
        }
    }

    private static long saturatedAdd(long left, long right) {
        return Long.MAX_VALUE - left < right ? Long.MAX_VALUE : left + right;
    }

    private static final class Usage {
        final int records;
        final long totalBytes;

        Usage(int records, long totalBytes) {
            this.records = records;
            this.totalBytes = totalBytes;
        }
    }

    private static String readUtf8(File file, int maximumBytes) throws IOException {
        BufferedInputStream input = new BufferedInputStream(new FileInputStream(file));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            byte[] buffer = new byte[4096];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > maximumBytes) {
                    throw new IOException("summary too large");
                }
                output.write(buffer, 0, count);
            }
        } finally {
            input.close();
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static boolean isAsciiLetterOrDigit(char value) {
        return value >= 'a' && value <= 'z'
                || value >= 'A' && value <= 'Z'
                || value >= '0' && value <= '9';
    }

    private static void deleteQuietly(File file) {
        if (file.exists() && !file.delete()) {
            file.deleteOnExit();
        }
    }
}