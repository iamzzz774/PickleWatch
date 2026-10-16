package com.iamzz.picklewatch;

import android.content.Context;
import com.iamzz.picklewatch.core.PendingSessionRepository;
import com.iamzz.picklewatch.core.SessionMetrics;
import com.iamzz.picklewatch.core.SessionRecordJson;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Stores only the compact JSON summary needed by BLE sync; no raw CSV is created. */
final class SessionStore {
    static final String SESSION_DIRECTORY = "sessions";
    private static final String SESSION_PREFERENCES = "session_state";
    private static final String CURRENT_SESSION = "current_session_id";
    private final File sessionsDirectory;
    private final String sessionId;
    private final long startedEpochMs;
    private final boolean rightHanded;

    private SessionStore(
            Context context, String sessionId, long startedEpochMs, boolean rightHanded) {
        sessionsDirectory = new File(context.getFilesDir(), SESSION_DIRECTORY);
        this.sessionId = sessionId;
        this.startedEpochMs = startedEpochMs;
        this.rightHanded = rightHanded;
    }

    static SessionStore startNew(Context context, long startedEpochMs) throws IOException {
        return startNew(context, startedEpochMs, true);
    }

    static SessionStore startNew(
            Context context, long startedEpochMs, boolean rightHanded) throws IOException {
        File directory = new File(context.getFilesDir(), SESSION_DIRECTORY);
        ensureDirectory(directory);
        String baseId = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US)
                .format(new Date(startedEpochMs));
        String id = baseId;
        int suffix = 2;
        while (new File(directory, id + ".json").exists()) id = baseId + "-" + suffix++;
        if (!setCurrentSession(context, id)) throw new IOException("无法登记当前会话");
        return new SessionStore(context, id, startedEpochMs, rightHanded);
    }

    static SessionStore resumeExisting(
            Context context, String sessionId, long startedEpochMs) throws IOException {
        return resumeExisting(context, sessionId, startedEpochMs, true);
    }

    static SessionStore resumeExisting(
            Context context,
            String sessionId,
            long startedEpochMs,
            boolean rightHanded) throws IOException {
        if (!isSafeSessionId(sessionId)) throw new IOException("会话标识无效");
        SessionStore store = new SessionStore(
                context, sessionId, startedEpochMs, rightHanded);
        ensureDirectory(store.sessionsDirectory);
        if (!setCurrentSession(context, sessionId)) throw new IOException("无法恢复当前会话");
        return store;
    }

    void complete(SessionMetrics.Snapshot snapshot, long endedEpochMs) throws IOException {
        String record = buildJsonRecord(snapshot, endedEpochMs);
        writeAtomically(new File(sessionsDirectory, sessionId + ".json"), record + "\n");
        // Individual summaries are the durable unsynced queue. The old aggregate
        // index is not authoritative and is removed to avoid stale synced entries.
        File legacyIndex = new File(sessionsDirectory, "index.json");
        if (legacyIndex.exists()) legacyIndex.delete();
    }

    private String buildJsonRecord(SessionMetrics.Snapshot snapshot, long endedEpochMs) {
        return SessionRecordJson.build(
                sessionId, startedEpochMs, endedEpochMs, snapshot, rightHanded);
    }


    String getSessionId() { return sessionId; }
    long getStartedEpochMs() { return startedEpochMs; }
    boolean isRightHanded() { return rightHanded; }
    File getJsonFile() { return new File(sessionsDirectory, sessionId + ".json"); }

    void discard(Context context) throws IOException {
        File summary = getJsonFile();
        File temporary = new File(summary.getParentFile(), summary.getName() + ".tmp");
        if (summary.exists() && !summary.delete()) throw new IOException("无法删除未保存会话");
        if (temporary.exists() && !temporary.delete()) throw new IOException("无法清理未保存会话");
        if (sessionId.equals(getCurrentExportSessionId(context))) {
            if (!context.getSharedPreferences(SESSION_PREFERENCES, Context.MODE_PRIVATE)
                    .edit().remove(CURRENT_SESSION).commit()) {
                throw new IOException("无法清除当前会话状态");
            }
        }
    }

    static List<PendingSessionRepository.Record> listPending(Context context) {
        return PendingSessionRepository.list(
                new File(context.getFilesDir(), SESSION_DIRECTORY));
    }

    static boolean deleteAcknowledged(Context context, String sessionId) throws IOException {
        boolean removed = PendingSessionRepository.removeAcknowledged(
                new File(context.getFilesDir(), SESSION_DIRECTORY), sessionId);
        if (removed && sessionId.equals(getCurrentExportSessionId(context))) {
            context.getSharedPreferences(SESSION_PREFERENCES, Context.MODE_PRIVATE)
                    .edit().remove(CURRENT_SESSION).commit();
        }
        return removed;
    }

    static boolean deleteAcknowledged(Context context, String sessionId, byte[] acknowledgedBytes) throws IOException {
        boolean removed = PendingSessionRepository.removeAcknowledged(
                new File(context.getFilesDir(), SESSION_DIRECTORY), sessionId, acknowledgedBytes);
        if (removed && sessionId.equals(getCurrentExportSessionId(context))) {
            context.getSharedPreferences(SESSION_PREFERENCES, Context.MODE_PRIVATE)
                    .edit().remove(CURRENT_SESSION).commit();
        }
        return removed;
    }

    static boolean deleteManually(Context context, String sessionId) throws IOException {
        boolean removed = PendingSessionRepository.removeManually(
                new File(context.getFilesDir(), SESSION_DIRECTORY), sessionId);
        if (removed && sessionId.equals(getCurrentExportSessionId(context))) {
            if (!context.getSharedPreferences(SESSION_PREFERENCES, Context.MODE_PRIVATE)
                    .edit().remove(CURRENT_SESSION).commit()) {
                throw new IOException("记录已删除，但当前会话状态清理失败");
            }
        }
        return removed;
    }

    static String getCurrentExportSessionId(Context context) {
        if (context == null) return null;
        String id = context.getSharedPreferences(SESSION_PREFERENCES, Context.MODE_PRIVATE)
                .getString(CURRENT_SESSION, null);
        return isSafeSessionId(id) ? id : null;
    }

    static boolean isSafeSessionId(String id) {
        return id != null && id.length() <= 64
                && id.matches("[A-Za-z0-9][A-Za-z0-9._-]*");
    }

    private static BufferedWriter utf8Writer(File file, boolean append) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file, append), "UTF-8"));
    }

    private static void writeAtomically(File file, String content) throws IOException {
        File temporary = new File(file.getParentFile(), file.getName() + ".tmp");
        BufferedWriter output = utf8Writer(temporary, false);
        try { output.write(content); output.flush(); } finally { output.close(); }
        if (!temporary.renameTo(file)) {
            BufferedWriter direct = utf8Writer(file, false);
            try { direct.write(content); } finally { direct.close(); }
            if (!temporary.delete()) temporary.deleteOnExit();
        }
    }

    private static void ensureDirectory(File directory) throws IOException {
        if ((!directory.exists() && !directory.mkdirs()) || !directory.isDirectory()) {
            throw new IOException("无法创建会话目录");
        }
    }

    private static boolean setCurrentSession(Context context, String sessionId) {
        return context.getSharedPreferences(SESSION_PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString(CURRENT_SESSION, sessionId).commit();
    }
}
