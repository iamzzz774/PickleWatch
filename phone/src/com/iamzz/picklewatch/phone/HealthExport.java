package com.iamzz.picklewatch.phone;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import com.iamzz.picklewatch.phone.core.HealthWorkout;
import com.iamzz.picklewatch.phone.core.SessionRepository;
import com.iamzz.picklewatch.phone.core.SessionSummary;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

final class HealthExport {
    static final String NOTICE = "开启后自动补传手机已保存的全部历史记录，并将新同步的匹克球运动、比分和挥拍统计写入 Health Connect（健康互联）。总热量为估算值，授权可选。不读取健康数据，关闭不删除已写入的数据。";
    static final String EXERCISE = "android.permission.health.WRITE_EXERCISE";
    static final String ENERGY = "android.permission.health.WRITE_TOTAL_CALORIES_BURNED";
    private static final ScheduledExecutorService IO = Executors.newSingleThreadScheduledExecutor();
    private static volatile long generation;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("health_export", Context.MODE_PRIVATE);
    }
    static boolean supported(Context c) {
        if (Build.VERSION.SDK_INT < 34) return false;
        try { return HealthApi34.available(c); }
        catch (RuntimeException | LinkageError unavailable) { return false; }
    }
    static boolean granted(Context c, String permission) {
        return Build.VERSION.SDK_INT >= 34 && c.checkSelfPermission(permission) == 0;
    }
    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    static synchronized void enable(Context c, boolean on) {
        generation++;
        if (on) prefs(c).edit().putBoolean("enabled", true).apply();
        else prefs(c).edit().clear().apply();
    }
    // The repository is the durable queue, including pre-upgrade and missed BLE events.
    private static final AtomicBoolean queued = new AtomicBoolean();
    private static ScheduledFuture<?> delayed;
    private static final Executor DIRECT = new Executor() {
        public void execute(Runnable task) { task.run(); }
    };
    static String status(Context c) {
        return prefs(c).getBoolean("incomplete", false) ? " · 有记录待重试" : "";
    }
    static void saved(Context c, String id) { retry(c); }
    static void retry(Context context) {
        if (!queued.compareAndSet(false, true)) return;
        Context c = context.getApplicationContext();
        IO.execute(new Runnable() { public void run() {
            queued.set(false);
            if (delayed != null) delayed.cancel(false);
            scan(c, generation, 0);
        }});
    }
    private static boolean allowed(Context c, long epoch) {
        return generation == epoch && enabled(c) && granted(c, EXERCISE);
    }
    private static void scan(Context c, long epoch, int attempt) {
        boolean failed = false;
        try {
            if (!allowed(c, epoch) || !supported(c)) return;
            SessionRepository repo = new SessionRepository(c.getFilesDir());
            SharedPreferences ledger = c.getSharedPreferences("health_versions", Context.MODE_PRIVATE);
            for (String id : repo.healthIds()) {
                if (!allowed(c, epoch)) return;
                long now = System.currentTimeMillis();
                SessionSummary s = repo.find(id, now);
                if (s == null || s.endedAtMs <= s.startedAtMs) continue;
                if (s.endedAtMs > now) { failed = true; continue; }
                try {
                    if (!send(c, epoch, ledger, new HealthWorkout(s))) failed = true;
                } catch (RuntimeException | LinkageError unavailable) { failed = true; }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return;
        } catch (RuntimeException | LinkageError unavailable) { failed = true; }
        synchronized (HealthExport.class) {
            if (epoch != generation || !enabled(c)) return;
            // Legacy q: entries are superseded by the complete local scan.
            SharedPreferences.Editor edit = prefs(c).edit().putBoolean("incomplete", failed);
            for (String k : prefs(c).getAll().keySet()) if (k.startsWith("q:")) edit.remove(k);
            edit.apply();
            if (failed && attempt < 3 && !queued.get()) {
                delayed = IO.schedule(new Runnable() { public void run() {
                    scan(c, epoch, attempt + 1);
                }}, 15L << (2 * attempt), TimeUnit.SECONDS);
            }
        }
    }
    private static String fingerprint(HealthWorkout w, boolean energy) {
        String data = w.start + "/" + w.end + "/" + w.notes + "/" + (energy ? w.calories : 0);
        try {
            return new java.math.BigInteger(1, MessageDigest.getInstance("SHA-256")
                    .digest(data.getBytes(StandardCharsets.UTF_8))).toString(16);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static boolean send(Context c, long epoch, SharedPreferences ledger, HealthWorkout w)
            throws InterruptedException {
        boolean energy = granted(c, ENERGY) && w.calories > 0;
        String key = w.clientId;
        String hash = fingerprint(w, energy);
        long version = ledger.getLong("v:" + key, 1L);
        if (!hash.equals(ledger.getString("hash:" + key, null))) {
            // Reserve before dispatch. A lost callback retries the identical version;
            // a score edit (even a revert) must supersede every earlier attempt.
            version++;
            if (!ledger.edit().putLong("v:" + key, version).putString("hash:" + key, hash).commit()) return false;
        } else if (ledger.getLong("done:" + key, 0L) == version) return true;
        CountDownLatch result = new CountDownLatch(1);
        AtomicBoolean success = new AtomicBoolean();
        if (!allowed(c, epoch)) return false;
        HealthApi34.insert(c, w, energy, version, DIRECT,
                new Runnable() { public void run() { success.set(true); result.countDown(); }},
                new Runnable() { public void run() { result.countDown(); }});
        // Only this dedicated worker waits. No repository lock spans provider I/O.
        if (!result.await(30, TimeUnit.SECONDS) || !success.get()) return false;
        ledger.edit().putLong("done:" + key, version).apply();
        return true;
    }
}
