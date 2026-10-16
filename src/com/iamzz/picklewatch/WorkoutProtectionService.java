package com.iamzz.picklewatch;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import com.iamzz.picklewatch.core.WorkoutFlowPolicy;


/** Foreground notification and CPU protection for workouts and bounded BLE sync. */
public final class WorkoutProtectionService extends Service {
    private static final String TAG = "PickleWatchProtect";
    private static final String ACTION_START =
            "com.iamzz.picklewatch.action.START_WORKOUT_PROTECTION";
    private static final String ACTION_STOP =
            "com.iamzz.picklewatch.action.STOP_WORKOUT_PROTECTION";
    private static final String ACTION_START_SYNC =
            "com.iamzz.picklewatch.action.START_SYNC_PROTECTION";
    private static final String ACTION_STOP_SYNC_SOON =
            "com.iamzz.picklewatch.action.STOP_SYNC_PROTECTION_SOON";
    private static final String STATE_SYNC = "SYNCING";
    private static final String EXTRA_STATE = "workout_state";
    private static final String PREFERENCES = "workout_protection";
    private static final String PREF_ACTIVE = "active";
    private static final String PREF_STATE = "state";
    private static final String CHANNEL_ID = "active_workout";
    private static final int NOTIFICATION_ID = 1201;
    private static final long SYNC_STOP_DELAY_MS = 15_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock cpuWakeLock;
    private String workoutState = WorkoutFlowPolicy.COUNTDOWN;

    private final Runnable syncStopRunnable = new Runnable() {
        @Override public void run() {
            if (STATE_SYNC.equals(workoutState)
                    && STATE_SYNC.equals(preferences().getString(PREF_STATE, ""))) {
                stopProtection();
            }
        }
    };

    public static void start(Context context, String state) {
        Intent intent = new Intent(context, WorkoutProtectionService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_STATE, state);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stop(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(
                PREFERENCES, Context.MODE_PRIVATE);
        if (STATE_SYNC.equals(preferences.getString(PREF_STATE, ""))) return;
        preferences.edit().clear().commit();
        context.stopService(new Intent(context, WorkoutProtectionService.class));
    }

    public static void startSync(Context context) {
        Intent intent = new Intent(context, WorkoutProtectionService.class);
        intent.setAction(ACTION_START_SYNC);
        intent.putExtra(EXTRA_STATE, STATE_SYNC);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    public static void stopSyncSoon(Context context) {
        Intent intent = new Intent(context, WorkoutProtectionService.class);
        intent.setAction(ACTION_STOP_SYNC_SOON);
        try { context.startService(intent); }
        catch (RuntimeException exception) {
            Log.w(TAG, "unable to schedule sync protection stop", exception);
        }
    }

    static Intent protectedActivityIntent(Context context) {
        Intent intent = new Intent(context, WorkoutActivity.class);
        intent.putExtra(MainActivity.EXTRA_START_PROTECTED_WORKOUT, true);
        return intent;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            if (!STATE_SYNC.equals(workoutState)) stopProtection();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP_SYNC_SOON.equals(action)) {
            if (STATE_SYNC.equals(workoutState)
                    || STATE_SYNC.equals(preferences().getString(PREF_STATE, ""))) {
                handler.removeCallbacks(syncStopRunnable);
                handler.postDelayed(syncStopRunnable, SYNC_STOP_DELAY_MS);
            }
            return START_STICKY;
        }
        handler.removeCallbacks(syncStopRunnable);
        if (ACTION_START_SYNC.equals(action)) {
            workoutState = STATE_SYNC;
        } else if (intent != null) {
            String requestedState = intent.getStringExtra(EXTRA_STATE);
            if (WorkoutFlowPolicy.isProtectedState(requestedState)) {
                workoutState = requestedState;
            }
        } else {
            workoutState = preferences().getString(
                    PREF_STATE, WorkoutFlowPolicy.COUNTDOWN);
        }
        if (!isServiceProtectedState(workoutState)) {
            stopProtection();
            return START_NOT_STICKY;
        }
        preferences().edit()
                .putBoolean(PREF_ACTIVE, true)
                .putString(PREF_STATE, workoutState)
                .commit();
        if (cpuWakeLock == null) {
            acquireCpuWakeLock();
        } else {
            // OPPO firmware may have removed the server-side registration while this
            // Java token still reports held. State/lifecycle updates are
            // infrequent, so replace the token instead of trusting isHeld().
            refreshCpuWakeLock();
        }
        startForeground(NOTIFICATION_ID, buildNotification());
        Log.i(TAG, "protection active state=" + workoutState
                + " cpuWakeLock=" + (cpuWakeLock != null && cpuWakeLock.isHeld()));
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        releaseCpuWakeLock();
        stopForeground(true);
        Log.i(TAG, "service destroyed; notification and CPU wake lock released");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopProtection() {
        preferences().edit().clear().commit();
        handler.removeCallbacksAndMessages(null);
        releaseCpuWakeLock();
        stopForeground(true);
        stopSelf();
        Log.i(TAG, "protection stopped; notification and CPU wake lock released");
    }

    private void acquireCpuWakeLock() {
        if (cpuWakeLock == null) {
            PowerManager manager = (PowerManager) getSystemService(POWER_SERVICE);
            if (manager == null) return;
            cpuWakeLock = manager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "PickleWatch:workout-cpu");
            cpuWakeLock.setReferenceCounted(false);
        }
        if (!cpuWakeLock.isHeld()) cpuWakeLock.acquire();
    }

    private void releaseCpuWakeLock() {
        if (cpuWakeLock != null && cpuWakeLock.isHeld()) cpuWakeLock.release();
    }

    private void refreshCpuWakeLock() {
        if (cpuWakeLock != null && cpuWakeLock.isHeld()) {
            try {
                cpuWakeLock.release();
            } catch (RuntimeException exception) {
                Log.w(TAG, "OPPO CPU wake-lock token was already cleared", exception);
            }
        }
        // Use a fresh Binder token as the OPPO power service can keep the
        // old Java WakeLock object marked held after removing its registration.
        cpuWakeLock = null;
        acquireCpuWakeLock();
        Log.i(TAG, "refreshed CPU wake lock after OPPO timeout"
                + " held=" + (cpuWakeLock != null && cpuWakeLock.isHeld()));
    }

    private Notification buildNotification() {
        NotificationManager manager =
                (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && manager != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "匹克球后台保护", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("运动记录与手机同步进行中");
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
        int pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) pendingIntentFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(
                this,
                0,
                recoveryActivityIntent()
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                pendingIntentFlags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(STATE_SYNC.equals(workoutState)
                        ? "正在同步匹克球记录" : "匹克球运动进行中")
                .setContentText(notificationStateText())
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_WORKOUT)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .build();
    }

    private String notificationStateText() {
        if (STATE_SYNC.equals(workoutState)) return "熄屏后仍会继续向手机发送";
        if (WorkoutFlowPolicy.PAUSED.equals(workoutState)) return "已暂停 · 返回可继续";
        if (WorkoutFlowPolicy.COUNTDOWN.equals(workoutState)) return "正在校准";
        return "正在记录 · 点按返回";
    }

    private boolean isServiceProtectedState(String state) {
        return STATE_SYNC.equals(state) || WorkoutFlowPolicy.isProtectedState(state);
    }

    private Intent recoveryActivityIntent() {
        Intent intent = STATE_SYNC.equals(workoutState)
                ? new Intent(this, MainActivity.class) : protectedActivityIntent(this);
        if (!STATE_SYNC.equals(workoutState)) {
            intent.putExtra(MainActivity.EXTRA_START_PROTECTED_WORKOUT, true);
        }
        return intent;
    }

    private SharedPreferences preferences() {
        return getSharedPreferences(PREFERENCES, MODE_PRIVATE);
    }

}
