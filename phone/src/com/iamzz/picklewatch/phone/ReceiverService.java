package com.iamzz.picklewatch.phone;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.iamzz.picklewatch.phone.core.SessionRepository;

import java.io.IOException;

/** Persistent foreground-service owner for background BLE receiving. */
public final class ReceiverService extends Service {
    static final String ACTION_PULL = "com.iamzz.picklewatch.phone.action.PULL";
    public static final String ACTION_START =
            "com.iamzz.picklewatch.phone.action.START_RECEIVER";
    public static final String ACTION_STOP =
            "com.iamzz.picklewatch.phone.action.STOP_RECEIVER";
    public static final String ACTION_STATUS =
            "com.iamzz.picklewatch.phone.action.RECEIVER_STATUS";
    public static final String ACTION_SESSIONS_CHANGED =
            "com.iamzz.picklewatch.phone.action.SESSIONS_CHANGED";
    private static final String PREFERENCES = "receiver_state";
    private static final String KEY_RUNNING = "running";
    private static final String KEY_STATUS = "status";
    private static final String KEY_ENABLED = "enabled";
    private static final String CHANNEL_ID = "ble_receiver";
    private static final int NOTIFICATION_ID = 2301;
    private static volatile boolean live, syncing;
    static boolean syncing() { return syncing; }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean stopRequested;
    private volatile String stopStatus = "应用已关闭，同步已停止";
    private BleReceiverServer server;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            preferences(this).edit().putBoolean(KEY_ENABLED, false).apply();
            stopStatus = "后台同步已关闭";
            stopReceiver(true);
            return START_NOT_STICKY;
        }
        if (ACTION_PULL.equals(action) && server != null) { server.requestPull(); return START_STICKY; }
        preferences(this).edit().putBoolean(KEY_ENABLED, true).apply();
        startForeground(NOTIFICATION_ID, buildNotification("等待手表发送记录"));
        HealthExport.retry(this);
        startReceiver(startId);
        if (ACTION_PULL.equals(action) && server != null) server.requestPull();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopReceiver(false);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private synchronized void startReceiver(final int startId) {
        if (server != null) return;
        stopRequested = false;
        stopStatus = "应用已关闭，同步已停止";
        setState(true, "后台同步已开启 · 正在准备…");
        final BleReceiverServer candidate = new BleReceiverServer(
                this,
                new SessionRepository(getFilesDir()),
                new BleReceiverServer.Listener() {
                    @Override
                    public void onReady() {
                        mainHandler.post(new Runnable() {
                            @Override public void run() {
                                if (stopRequested) return;
                                setState(true, "后台同步已开启 · 等待手表发送记录");
                            }
                        });
                    }

                    @Override
                    public void onSessionStored() {
                        mainHandler.post(new Runnable() {
                            @Override public void run() {
                                sendLocalBroadcast(ACTION_SESSIONS_CHANGED);
                                setState(true, "刚刚收到手表运动记录");
                            }
                        });
                    }



                    @Override public void onStatus(final String stage, final String failure) {
                        mainHandler.post(new Runnable() { @Override public void run() {
                            if (stopRequested) return;
                            setState(true, stage + (failure.isEmpty() ? "" : " · 上次失败：" + failure));
                        }});
                    }

                    @Override
                    public void onFatal(final String message) {
                        mainHandler.post(new Runnable() {
                            @Override public void run() {
                                if (!stopRequested) {
                                    stopStatus = message == null ? "自动同步意外停止" : message;
                                    stopReceiver(true);
                                }
                            }
                        });
                    }
                });
        server = candidate;
        try {
            candidate.start();
        } catch (IOException exception) {
            server = null;
            startupFailed(startId, exception.getMessage() == null
                    ? "无法开启自动同步" : exception.getMessage());
        } catch (RuntimeException exception) {
            server = null;
            startupFailed(startId, "无法开启自动同步");
        }
    }

    private void startupFailed(int startId, String message) {
        stopRequested = true;
        stopStatus = message;
        setState(false, message);
        stopSelf(startId);
    }

    private synchronized void stopReceiver(boolean stopSelfAfter) {
        stopRequested = true;
        if (server != null) {
            server.stop();
            server = null;
        }
        setState(false, stopStatus);
        if (stopSelfAfter) {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
            stopSelf();
        }
    }

    private void setState(boolean running, String status) {
        syncing = running && server != null && server.syncing();
        live = running;
        getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .edit().putBoolean(KEY_RUNNING, running).putString(KEY_STATUS, status).apply();
        sendLocalBroadcast(ACTION_STATUS);
        if (running) {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(status));
        }
    }

    private void sendLocalBroadcast(String action) {
        Intent intent = new Intent(action);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }

    static void activityStarted(Context context) {
        startPersistent(context);
    }

    static void startPersistent(Context context) {
        if (context == null) return;
        Intent intent = new Intent(context, ReceiverService.class);
        intent.setAction(ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
        } catch (RuntimeException ignored) { }
    }

    static void restoreIfEnabled(Context context) {
        if (context != null && preferences(context).getBoolean(KEY_ENABLED, false)) {
            startPersistent(context);
        }
    }

    static boolean isRunning(Context context) { return live; }

    static String getStatus(Context context) {
        SharedPreferences preferences = preferences(context);
        if (!live && preferences.getBoolean(KEY_RUNNING, false)) {
            return "同步已停止，保持应用打开即可重新开启";
        }
        return preferences.getString(KEY_STATUS, "打开应用后自动同步");
    }

    private Notification buildNotification(String detail) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && manager != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "手表记录同步", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("在手机锁屏或应用后台时接收 PickleWatch 记录");
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent content = PendingIntent.getActivity(this, 0, open, flags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("PickleWatch 后台同步")
                .setContentText(detail).setContentIntent(content)
                .setOngoing(true).setOnlyAlertOnce(true).build();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}