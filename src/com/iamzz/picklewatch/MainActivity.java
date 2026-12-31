package com.iamzz.picklewatch;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ViewFlipper;

import com.iamzz.picklewatch.core.HeartRateParser;
import com.iamzz.picklewatch.core.PendingSessionRepository;
import com.iamzz.picklewatch.core.SessionMetrics;
import com.iamzz.picklewatch.core.SensorPairingPolicy;
import com.iamzz.picklewatch.core.SessionSavePolicy;
import com.iamzz.picklewatch.core.SwingDetector;
import com.iamzz.picklewatch.core.BleSyncResult;
import com.iamzz.picklewatch.core.BatchSyncRetryPolicy;
import com.iamzz.picklewatch.core.PendingBatchSnapshot;
import com.iamzz.picklewatch.protocol.BleBatchProtocol;
import com.iamzz.picklewatch.core.WatchUiFormat;
import com.iamzz.picklewatch.core.WatchUiLayout;
import com.iamzz.picklewatch.core.WatchRoundPages;
import com.iamzz.picklewatch.core.RoundScreen;
import com.iamzz.picklewatch.core.WorkoutFlowPolicy;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class MainActivity extends Activity implements SensorEventListener {
    private enum AppState {
        IDLE,
        COUNTDOWN,
        RECORDING,
        PAUSED,
        SUMMARY
    }

    private interface SyncCompletion {
        void onFinished(boolean success, boolean attemptConsumed,
                        boolean retryable, String message);
    }

    private enum SyncUiState {
        NOT_TRIED,
        SYNCING,
        SUCCESS,
        PAIRING_REQUIRED,
        CLEANUP_FAILED,
        FAILED
    }

    private static final int REQUEST_BODY_SENSORS = 40;
    private static final int REQUEST_BLE_SYNC = 41;
    private static final int REQUEST_NOTIFICATIONS = 42;
    // Pickleball palette: optic ball yellow-green on a true black court.
    private static final int COLOR_BACKGROUND = Color.rgb(0, 0, 0);
    private static final int COLOR_TEXT = Color.rgb(255, 255, 255);
    private static final int COLOR_MUTED = Color.rgb(168, 176, 192);
    private static final int COLOR_ACCENT = Color.rgb(223, 255, 63);
    private static final int COLOR_POSITIVE = Color.rgb(184, 255, 77);
    private static final int COLOR_DANGER = Color.rgb(255, 105, 105);
    private static final String SETTINGS_PREFERENCES = "settings";
    private static final String PREF_RIGHT_HANDED = "right_handed";
    private static final String PREF_NOTIFICATION_PERMISSION_REQUESTED =
            "notification_permission_requested";
    public static final String EXTRA_START_PROTECTED_WORKOUT =
            "com.iamzz.picklewatch.extra.START_PROTECTED_WORKOUT";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean screenStateReceiverRegistered;
    private final Runnable restoreWorkoutPageRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isWorkoutSessionPage()) {
                return;
            }
            PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
            if (powerManager != null && !powerManager.isInteractive()) {
                return;
            }
            Intent intent = new Intent(MainActivity.this, MainActivity.this.getClass());
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
            android.util.Log.i("PickleWatchScreen",
                    "requested workout restore after screen-on; state=" + state
                            + " page=" + recordingPage);
        }
    };
    private final BroadcastReceiver screenStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())
                    || Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
                scheduleWorkoutPageRestore();
                refreshHomeClock();
            } else if (Intent.ACTION_TIME_TICK.equals(intent.getAction())
                    || Intent.ACTION_TIME_CHANGED.equals(intent.getAction())
                    || Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction())) {
                refreshHomeClock();
            }
        }
    };
    private final float[] latestAcceleration = new float[3];
    private final float[] latestGyroscope = new float[3];

    private SensorManager sensorManager;
    private Sensor accelerometer;
    private Sensor gyroscope;
    private Sensor heartRateSensor;
    private Sensor vendorHeartRateSensor;
    private boolean sensorsRegistered;
    private long accelerationReceiptMs = Long.MIN_VALUE, heartReceiptMs = Long.MIN_VALUE;
    private boolean hasGyroscopeSample;
    private long latestGyroscopeTimestampNs = Long.MIN_VALUE;
    private long latestGyroscopeReceiptElapsedNs = Long.MIN_VALUE;
    private long rejectedSensorPairCount;
    private long acceptedSensorPairCount;
    private boolean pendingStartAfterPermission;
    private boolean pendingSyncAfterBlePermission;
    private boolean pendingBatchSyncAfterBlePermission;
    private File pendingSummaryFileAfterBlePermission;
    private String pendingSummaryIdAfterBlePermission;
    private boolean pendingSummaryToastAfterBlePermission;
    private boolean heartRatePermissionDenied;
    private boolean heartRateRegistrationFailed;
    private boolean roundLayout;
    private int latestHeartRate;
    private int unreliableSensorCount;

    private AppState state = AppState.IDLE;
    private PowerManager.WakeLock workoutScreenWakeLock;
    private SwingDetector detector;
    private SessionMetrics metrics = new SessionMetrics();
    private SessionStore sessionStore;
    private int countdownNumber;
    private boolean rightHanded = true;
    private boolean lastSessionSaved;
    private boolean activityDestroyed;

    private TextView countdownText;
    private TextView timeText;
    private TextView systemTimeText;
    private MetricTileView swingsText;
    private TextView totalSwingText;
    private MetricTileView cadenceText;
    private MetricTileView intensityText;
    private MetricTileView speedText;
    private TextView classText;
    private TextView heartText;
    private TextView controlStateText;
    private SensorStatusView sensorStatusView;
    private Button myScoreButton;
    private Button opponentScoreButton;
    private Button pauseResumeButton;
    private TextView syncStatusText;
    private Button retrySyncButton;
    private RecordingPager recordingPager;
    private RoundScreenView roundView;
    private RoundScreenView roundDialogView;
    private int recordingPage;
    private boolean historyVisible;
    private SyncUiState syncUiState = SyncUiState.NOT_TRIED;
    private final ArrayList<PendingSessionRepository.Record> batchSyncQueue =
            new ArrayList<PendingSessionRepository.Record>();
    private boolean batchSyncing;
    private int batchSyncTotal;
    private int batchSyncCompleted;
    private int batchSyncFailed;
    private String lastBatchFailure = "";
    private String lastSyncFailure = "";
    private int batchSyncAttempt;

    private final Runnable timerRunnable = new Runnable() {
        @Override
        public void run() {
            if (state == AppState.RECORDING || state == AppState.PAUSED) {
                updateRecordingValues();
                handler.postDelayed(this, 500L);
            }
        }
    };

    private String actualBattery="--%";
    private boolean batteryReceiverRegistered;
    private final android.content.BroadcastReceiver batteryReceiver=new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            actualBattery=com.iamzz.picklewatch.core.DeviceBattery.label(
                intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL,-1),
                intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE,-1),
                intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS,-1));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        registerReceiver(batteryReceiver,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        batteryReceiverRegistered=true;
        IntentFilter screenFilter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        screenFilter.addAction(Intent.ACTION_USER_PRESENT);
        screenFilter.addAction(Intent.ACTION_TIME_TICK);
        screenFilter.addAction(Intent.ACTION_TIME_CHANGED);
        screenFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(screenStateReceiver, screenFilter);
        screenStateReceiverRegistered = true;
        roundLayout = getResources().getBoolean(R.bool.round_variant)
                || getResources().getConfiguration().isScreenRound();
        loadWatchSettings();
        metrics = new SessionMetrics();
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensorManager != null) {
            accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            heartRateSensor = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE);
            for (Sensor candidate : sensorManager.getSensorList(Sensor.TYPE_ALL)) {
                if ("com.google.wear.sensor.ppg_hrm".equals(candidate.getStringType())
                        || "PPG_HRM".equalsIgnoreCase(candidate.getName())) {
                    vendorHeartRateSensor = candidate;
                    break;
                }
            }
        }
        restoreState(savedInstanceState);
        applyImmersiveMode();
        renderState();
        if (getIntent().getBooleanExtra(EXTRA_START_PROTECTED_WORKOUT, false)
                && state == AppState.IDLE) {
            getIntent().removeExtra(EXTRA_START_PROTECTED_WORKOUT);
            handler.post(new Runnable() {
                @Override public void run() { startCountdown(); }
            });
        }

    }

    @Override
    protected void onResume() {
        super.onResume();
        if (getClass() == MainActivity.class && com.iamzz.picklewatch.core.WatchWorkoutHostPolicy.requiresProtectedHost(Build.MODEL)
                && WorkoutActivity.resumeExistingWorkout(this)) return;
        handler.removeCallbacks(restoreWorkoutPageRunnable);
        applyImmersiveMode();
        updateKeepScreenOn();
        applySystemBackPolicy();
        refreshHomeClock();
        pullResumed = true;
        updatePullListener();
    }

    private boolean pullResumed;
    private final Runnable retryListener = new Runnable() {
        @Override public void run() { updatePullListener(); }
    };
    boolean canAcceptPull() {
        return pullResumed && !activityDestroyed && hasWindowFocus() && roundLayout
                && state == AppState.IDLE && !historyVisible && roundDialogView == null
                && !batchSyncing && !pendingBatchSyncAfterBlePermission && !pendingSyncAfterBlePermission
                && pendingSummaryFileAfterBlePermission == null && canSyncNow() && missingBlePermissions().length == 0;
    }
    void retryPullListener() {
        handler.removeCallbacks(retryListener);
        handler.postDelayed(retryListener, 3500L);
    }
    private final com.iamzz.picklewatch.core.SyncDisplay syncDisplay = new com.iamzz.picklewatch.core.SyncDisplay();
    private CharSequence previousWindowTitle;
    private boolean protectingSync;
    private final Runnable displayDeadline = new Runnable() {
        @Override public void run() { updateSyncDisplay(); }
    };

    void updateSyncDisplay() {
        handler.removeCallbacks(displayDeadline);
        long now = android.os.SystemClock.elapsedRealtime();
        boolean visible = pullResumed && !activityDestroyed && hasWindowFocus()
                && state == AppState.IDLE && !WorkoutActivity.hasActiveWorkout();
        boolean busy = syncInProgress() || BleSyncManager.pullConnecting();
        boolean hold = syncDisplay.hold(now, visible, roundLayout && !historyVisible && roundDialogView == null, busy);
        Window window = getWindow();
        if (hold) {
            if (!protectingSync && com.iamzz.picklewatch.core.SyncDisplay.usesWristHint(Build.MODEL)) {
                WindowManager.LayoutParams attrs = window.getAttributes();
                previousWindowTitle = attrs.getTitle();
                attrs.setTitle("TITLE_KEEP_SCREEN_ON");
                window.setAttributes(attrs);
            }
            protectingSync = true;
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            handler.postDelayed(displayDeadline, busy ? 500L : Math.max(1L, syncDisplay.remaining(now)));
        } else if (protectingSync) {
            protectingSync = false;
            if (previousWindowTitle != null) {
                WindowManager.LayoutParams attrs = window.getAttributes();
                attrs.setTitle(previousWindowTitle);
                window.setAttributes(attrs);
                previousWindowTitle = null;
            }
            if (!WorkoutFlowPolicy.shouldHoldResources(state.name()))
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void updatePullListener() {
        updateSyncDisplay();
        handler.removeCallbacks(retryListener);
        if (canAcceptPull()) BleSyncManager.get(this).listen(this);
        else BleSyncManager.get(this).stopListening(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) refreshHomeClock();
        updatePullListener();
    }

    @Override
    public void dump(String prefix, java.io.FileDescriptor fd, java.io.PrintWriter writer,
            String[] args) {
        super.dump(prefix, fd, writer, args);
        // Counts/clock markers only: no raw motion, heart-rate values, or history.
        writer.println(prefix + "PickleWatchDiagnostics state=" + state
                + " syncDisplay=" + protectingSync
                + " protected=" + isWorkoutSessionPage()
                + " sensorsRegistered=" + sensorsRegistered
                + " acceptedPairs=" + acceptedSensorPairCount
                + " accelerationReceiptMs=" + accelerationReceiptMs
                + " gyroReceiptNs=" + latestGyroscopeReceiptElapsedNs
                + " screenLockHeld=" + (workoutScreenWakeLock != null
                    && workoutScreenWakeLock.isHeld()));
    }

    @Override
    protected void onStop() {
        android.util.Log.i("PickleWatchLifecycle",
                "onStop state=" + state
                        + " protected=" + isWorkoutSessionPage()
                        + " finishing=" + isFinishing());
        super.onStop();
    }

    @Override
    public void onBackPressed() {
        if (isWorkoutSessionPage()) {
            handleActiveSessionExitGesture();
            return;
        }
        if (state == AppState.IDLE && historyVisible) {
            historyVisible = false;
            renderState();
            return;
        }
        if (state == AppState.SUMMARY) {
            startNewSession();
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void finish() {
        // OPPO Watch can turn a right swipe directly into finish() without
        // dispatching onBackPressed(), so both paths share the same guard.
        if (isWorkoutSessionPage()) {
            handleActiveSessionExitGesture();
            return;
        }
        if (state == AppState.IDLE && historyVisible) {
            historyVisible = false;
            renderState();
            return;
        }
        if (state == AppState.SUMMARY) {
            startNewSession();
            return;
        }
        super.finish();
    }

    private boolean isWorkoutSessionPage() {
        // From the moment Start enters calibration, only the in-app hold-to-end
        // flow may leave the workout. Back, edge-dismiss, wrist-down and display
        // transitions must not return to Home.
        return WorkoutFlowPolicy.isProtectedState(state.name());
    }

    final boolean hasProtectedWorkout() {
        return isWorkoutSessionPage();
    }

    private void applySystemBackPolicy() {
        // The watch framework wraps android.R.id.content in the vendor-modified
        // SwipeDismissLayout. Its public hidden method is page-scoped here:
        // disable dismissal on both workout pages, enable it everywhere else.
        View swipeDismissLayout = findViewById(android.R.id.content);
        if (swipeDismissLayout == null
                || !"com.android.internal.widget.SwipeDismissLayout".equals(
                        swipeDismissLayout.getClass().getName())) {
            return;
        }
        boolean dismissable = !isWorkoutSessionPage();
        try {
            java.lang.reflect.Method setter = swipeDismissLayout.getClass()
                    .getMethod("setDismissable", Boolean.TYPE);
            setter.invoke(swipeDismissLayout, Boolean.valueOf(dismissable));
            android.util.Log.i("PickleWatchSwipe",
                    "setDismissable=" + dismissable
                            + " state=" + state + " page=" + recordingPage);
        } catch (Exception exception) {
            android.util.Log.e("PickleWatchSwipe",
                    "Unable to apply page-scoped swipe policy", exception);
        }
    }

    private void showActiveSwipeBlockedToast() {
        if (roundLayout) {
            showMessage("运动中不支持右滑退出", Toast.LENGTH_SHORT);
            return;
        }
        TextView message = new TextView(this);
        message.setText("运动中不支持右滑退出");
        message.setTextColor(Color.BLACK);
        message.setTextSize(14);
        message.setGravity(Gravity.CENTER);
        message.setMaxLines(1);
        message.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xEAF4F4F4);
        background.setCornerRadius(dp(18));
        message.setBackground(background);
        Toast toast = new Toast(getApplicationContext());
        toast.setDuration(Toast.LENGTH_SHORT);
        toast.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(42));
        toast.setView(message);
        toast.show();
    }

    private void handleActiveSessionExitGesture() {
        getWindow().getDecorView().performHapticFeedback(
                HapticFeedbackConstants.KEYBOARD_TAP);
        showActiveSwipeBlockedToast();
    }

    @Override
    protected void onPause() {
        pullResumed = false;
        updatePullListener();
        if (roundView != null) roundView.cancelPendingInput();
        if (roundDialogView != null) roundDialogView.cancelPendingInput();
        if (isWorkoutSessionPage()) {
            // Wrist-down/display transitions can pause the Activity even while
            // FLAG_KEEP_SCREEN_ON is set. Keep calibration, its timer, and the
            // live workout sensors running so wake-up returns to the workout
            // instead of cancelling calibration back to Home.
            super.onPause();
            return;
        }
        unregisterSensors();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        activityDestroyed = true;
        updatePullListener();
        if(batteryReceiverRegistered){unregisterReceiver(batteryReceiver);batteryReceiverRegistered=false;}
        handler.removeCallbacksAndMessages(null);
        if (screenStateReceiverRegistered) {
            unregisterReceiver(screenStateReceiver);
            screenStateReceiverRegistered = false;
        }
        unregisterSensors();
        releaseWorkoutScreenWakeLock();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("app_state", state.name());
        if (sessionStore != null) {
            outState.putString("session_id", sessionStore.getSessionId());
            outState.putLong("session_started_epoch", sessionStore.getStartedEpochMs());
        }
        outState.putBoolean("pending_sensor_permission", pendingStartAfterPermission);
        outState.putBoolean("heart_permission_denied", heartRatePermissionDenied);
        outState.putInt("recording_page", recordingPage);
        SessionMetrics.Snapshot snapshot = metrics.snapshot(SystemClock.elapsedRealtime());
        outState.putLong("active_ms", snapshot.activeDurationMs);
        outState.putInt("swings", snapshot.swingCount);
        outState.putInt("forehand", snapshot.forehandCount);
        outState.putInt("backhand", snapshot.backhandCount);
        outState.putInt("serve", snapshot.serveCount);
        outState.putInt("other", snapshot.otherCount);
        outState.putDouble("intensity_total", snapshot.intensityTotal);
        outState.putDouble("intensity_max", snapshot.maxIntensity);
        outState.putDouble("speed_total_kmh", snapshot.estimatedSpeedTotalKmh);
        outState.putDouble("speed_max_kmh", snapshot.maxEstimatedSpeedKmh);
        outState.putInt("heart_current", snapshot.currentHeartRate);
        outState.putLong("heart_total", snapshot.heartRateTotal);
        outState.putInt("heart_samples", snapshot.heartRateSamples);
        outState.putInt("heart_max", snapshot.maxHeartRate);
        outState.putInt("score_us", snapshot.myScore);
        outState.putInt("score_opponent", snapshot.opponentScore);
        outState.putInt("rally_count", snapshot.rallyCount);
        outState.putInt("rally_current_swings", snapshot.currentRallySwingCount);
        outState.putInt("rally_longest_swings", snapshot.longestRallySwingCount);
        outState.putLong("last_swing_elapsed", snapshot.lastSwingElapsedRealtimeMs);
        outState.putInt("session_weight_kg", snapshot.bodyWeightKg);
        outState.putBoolean("session_right_handed",
                sessionStore == null ? rightHanded : sessionStore.isRightHanded());
        int eventCount = snapshot.swingEvents.size();
        long[] eventOffsets = new long[eventCount];
        String[] eventClasses = new String[eventCount];
        double[] eventIntensities = new double[eventCount];
        double[] eventSpeeds = new double[eventCount];
        int[] eventRallies = new int[eventCount];
        for (int index = 0; index < eventCount; index++) {
            SessionMetrics.SwingEvent event = snapshot.swingEvents.get(index);
            eventOffsets[index] = event.activeOffsetMs;
            eventClasses[index] = event.classification;
            eventIntensities[index] = event.intensity;
            eventSpeeds[index] = event.estimatedSpeedKmh;
            eventRallies[index] = event.rallyNumber;
        }
        outState.putLongArray("swing_event_offsets", eventOffsets);
        outState.putStringArray("swing_event_classes", eventClasses);
        outState.putDoubleArray("swing_event_intensities", eventIntensities);
        outState.putDoubleArray("swing_event_speeds", eventSpeeds);
        outState.putIntArray("swing_event_rallies", eventRallies);
        outState.putBoolean("swing_events_truncated", snapshot.swingEventsTruncated);
    }

    private void restoreState(Bundle saved) {
        if (saved == null) {
            return;
        }
        SessionMetrics.Snapshot snapshot = new SessionMetrics.Snapshot(
                saved.getLong("active_ms", 0L),
                saved.getInt("swings", 0),
                saved.getInt("forehand", 0),
                saved.getInt("backhand", 0),
                saved.getInt("serve", 0),
                saved.getInt("other", 0),
                saved.getDouble("intensity_total", 0.0),
                saved.getDouble("intensity_max", 0.0),
                saved.getInt("heart_current", 0),
                saved.getLong("heart_total", 0L),
                saved.getInt("heart_samples", 0),
                saved.getInt("heart_max", 0),
                saved.getInt("score_us", 0),
                saved.getInt("score_opponent", 0),
                saved.getInt("rally_count", 0),
                saved.getInt("rally_current_swings", 0),
                saved.getInt("rally_longest_swings", 0),
                saved.getLong("last_swing_elapsed", -1L),
                saved.getInt("session_weight_kg", SessionMetrics.DEFAULT_WEIGHT_KG),
                saved.getDouble("speed_total_kmh", 0.0),
                saved.getDouble("speed_max_kmh", 0.0),
                restoreSwingEvents(saved),
                saved.getBoolean("swing_events_truncated", false));
        metrics = SessionMetrics.fromSnapshot(snapshot);
        latestHeartRate = snapshot.currentHeartRate;
        pendingStartAfterPermission =
                saved.getBoolean("pending_sensor_permission", false);
        heartRatePermissionDenied = saved.getBoolean("heart_permission_denied", false);
        recordingPage = saved.getInt("recording_page", 0) == 1 ? 1 : 0;


        String savedState = saved.getString("app_state", AppState.IDLE.name());
        try {
            state = AppState.valueOf(savedState);
        } catch (IllegalArgumentException ignored) {
            state = AppState.IDLE;
        }
        if (state == AppState.RECORDING) {
            state = AppState.PAUSED;
        } else if (state == AppState.COUNTDOWN) {
            state = AppState.IDLE;
        }

        String sessionId = saved.getString("session_id");
        long started = saved.getLong("session_started_epoch", 0L);
        if (sessionId != null && started > 0L) {
            try {
                sessionStore = SessionStore.resumeExisting(
                        this, sessionId, started,
                        saved.getBoolean("session_right_handed", rightHanded));
            } catch (IOException exception) {
                sessionStore = null;
                state = AppState.IDLE;
                metrics = new SessionMetrics();
            }
        } else if (state == AppState.PAUSED || state == AppState.SUMMARY) {
            state = AppState.IDLE;
            metrics = new SessionMetrics();
        }
        if (state == AppState.SUMMARY && sessionStore != null) {
            syncUiState = BleSyncManager.SAVED_SUCCESS.equals(
                    BleSyncManager.get(this).getSavedState(sessionStore.getSessionId()))
                    ? SyncUiState.SUCCESS : SyncUiState.FAILED;
        }
    }

    private static List<SessionMetrics.SwingEvent> restoreSwingEvents(Bundle saved) {
        long[] offsets = saved.getLongArray("swing_event_offsets");
        String[] classes = saved.getStringArray("swing_event_classes");
        double[] intensities = saved.getDoubleArray("swing_event_intensities");
        double[] speeds = saved.getDoubleArray("swing_event_speeds");
        int[] rallies = saved.getIntArray("swing_event_rallies");
        if (offsets == null || classes == null || intensities == null
                || speeds == null || rallies == null) {
            return java.util.Collections.emptyList();
        }
        int count = Math.min(SessionMetrics.MAX_SWING_EVENTS,
                Math.min(offsets.length, Math.min(classes.length,
                        Math.min(intensities.length, Math.min(speeds.length, rallies.length)))));
        ArrayList<SessionMetrics.SwingEvent> events =
                new ArrayList<SessionMetrics.SwingEvent>(count);
        for (int index = 0; index < count; index++) {
            events.add(new SessionMetrics.SwingEvent(
                    offsets[index], classes[index], intensities[index],
                    speeds[index], rallies[index]));
        }
        return events;
    }

    private boolean syncInProgress() {
        return batchSyncing || BleSyncManager.isTransferInProgress()
                || pendingBatchSyncAfterBlePermission || pendingSyncAfterBlePermission
                || pendingSummaryFileAfterBlePermission != null;
    }

    private boolean canStartWorkoutNow() {
        if (!syncInProgress()) return true;
        showMessage("同步中，请稍后开始", Toast.LENGTH_SHORT);
        return false;
    }

    private boolean canSyncNow() {
        return com.iamzz.picklewatch.core.ManualSyncPolicy.maySync(
                state.name(), WorkoutActivity.hasActiveWorkout(), pendingStartAfterPermission);
    }

    private final Runnable idleSyncRefresh = new Runnable() {
        @Override public void run() {
            if (state == AppState.IDLE && !activityDestroyed) renderState();
        }
    };

    private void requestStart() {
        if (!canStartWorkoutNow()) return;
        if (state != AppState.IDLE || pendingStartAfterPermission) {
            return;
        }
        SharedPreferences preferences = getSharedPreferences(
                SETTINGS_PREFERENCES, MODE_PRIVATE);
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && !preferences.getBoolean(
                        PREF_NOTIFICATION_PERMISSION_REQUESTED, false)) {
            preferences.edit().putBoolean(
                    PREF_NOTIFICATION_PERMISSION_REQUESTED, true).apply();
            pendingStartAfterPermission = true;
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
            return;
        }
        requestBodySensorsOrStart();
    }

    private void requestBodySensorsOrStart() {
        if ((heartRateSensor != null || vendorHeartRateSensor != null)
                && checkSelfPermission(Manifest.permission.BODY_SENSORS)
                != PackageManager.PERMISSION_GRANTED) {
            pendingStartAfterPermission = true;
            requestPermissions(
                    new String[]{Manifest.permission.BODY_SENSORS},
                    REQUEST_BODY_SENSORS);
            return;
        }
        startCountdown();
    }





    private String[] missingBlePermissions() {
        java.util.ArrayList<String> missing = new java.util.ArrayList<String>();
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        }
        return missing.toArray(new String[missing.size()]);
    }

    private static boolean allPermissionsGranted(int[] grantResults) {
        if (grantResults.length == 0) return false;
        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BODY_SENSORS) {
            pendingStartAfterPermission = false;
            heartRatePermissionDenied = grantResults.length == 0
                    || grantResults[0] != PackageManager.PERMISSION_GRANTED;
            if (state == AppState.IDLE && !isFinishing()) {
                startCountdown();
            }
        } else if (requestCode == REQUEST_NOTIFICATIONS) {
            pendingStartAfterPermission = false;
            // Notification permission is optional; the workout and its health
            // foreground service must still start when the user declines it.
            if (state == AppState.IDLE && !isFinishing()) {
                requestBodySensorsOrStart();
            }
        } else if (requestCode == REQUEST_BLE_SYNC) {
            boolean resumeBatch = pendingBatchSyncAfterBlePermission;
            boolean resumeCurrent = pendingSyncAfterBlePermission;
                File resumeFile = pendingSummaryFileAfterBlePermission;
            String resumeId = pendingSummaryIdAfterBlePermission;
            boolean resumeToast = pendingSummaryToastAfterBlePermission;
            pendingBatchSyncAfterBlePermission = false;
            pendingSyncAfterBlePermission = false;
            pendingSummaryFileAfterBlePermission = null;
            pendingSummaryIdAfterBlePermission = null;
            pendingSummaryToastAfterBlePermission = false;
            if (!allPermissionsGranted(grantResults)) {
                if (resumeBatch || resumeCurrent || resumeFile != null) {
                    syncUiState = SyncUiState.FAILED;
                    updateSyncUi();
                    showMessage("需要附近设备权限才能向手机同步", Toast.LENGTH_LONG);
                }
                return;
            }
            if (!canSyncNow()) return;
            if (resumeBatch) {
                requestBatchSync();
            } else if (resumeCurrent) {
                requestSessionSync(true);
            } else if (resumeFile != null && resumeId != null) {
                syncSummaryFile(resumeFile, resumeId, resumeToast);
            }
        }
    }

    private void startCountdown() {
        if (!canStartWorkoutNow()) return;
        if (state != AppState.IDLE) {
            return;
        }
        if (com.iamzz.picklewatch.core.WatchWorkoutHostPolicy.requiresProtectedHost(Build.MODEL) && !(this instanceof WorkoutActivity)) {
            startActivity(WorkoutProtectionService.protectedActivityIntent(this));
            return;
        }
        loadWatchSettings();
        latestHeartRate = 0;
        accelerationReceiptMs = heartReceiptMs = Long.MIN_VALUE;
        hasGyroscopeSample = false;
        heartRateRegistrationFailed = false;
        unreliableSensorCount = 0;
        metrics = new SessionMetrics();
        detector = new SwingDetector(SwingDetector.Config.handedDefaults(rightHanded));
        countdownNumber = 3;
        state = AppState.COUNTDOWN;
        updateKeepScreenOn();
        renderState();
        registerSensors();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (state != AppState.COUNTDOWN) {
                    return;
                }
                countdownNumber--;
                if (countdownNumber <= 0) {
                    beginRecording();
                } else {
                    if (countdownText != null) {
                        countdownText.setText(Integer.toString(countdownNumber));
                    }
                    if (roundLayout) renderCountdown();
                    handler.postDelayed(this, 1000L);
                }
            }
        }, 1000L);
    }

    private void beginRecording() {
        if (state != AppState.COUNTDOWN) {
            return;
        }
        detector.finishCalibration();
        long epochNow = System.currentTimeMillis();
        try {
            sessionStore = SessionStore.startNew(this, epochNow, rightHanded);
        } catch (IOException exception) {
            unregisterSensors();
            state = AppState.IDLE;
            detector = null;
            showMessage("无法创建会话文件：" + safeMessage(exception), Toast.LENGTH_LONG);
            renderState();
            return;
        }
        metrics.start(SystemClock.elapsedRealtime());
        state = AppState.RECORDING;
        updateKeepScreenOn();
        renderState();
        vibrateRecordingStarted();

    }







    @SuppressWarnings("deprecation")
    private void vibrateRecordingStarted() {
        Vibrator vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(120L);
        }
    }

    private void pauseSession() {
        if (state != AppState.RECORDING) {
            return;
        }
        metrics.pause(SystemClock.elapsedRealtime());
        unregisterSensors();
        state = AppState.PAUSED;
        updateKeepScreenOn();
        refreshRecordingStateUi();
    }

    private void resumeSession() {
        if (state != AppState.PAUSED || sessionStore == null) {
            return;
        }
        if (detector == null) {
            detector = new SwingDetector(SwingDetector.Config.handedDefaults(rightHanded));
            detector.finishCalibration();
        }
        metrics.resume(SystemClock.elapsedRealtime());
        state = AppState.RECORDING;
        if (roundLayout) {
            updateKeepScreenOn();
            refreshRecordingStateUi();
            // OWW251 can submit a partial compositor buffer when vendor sensor
            // registration and the resumed control page redraw share a frame.
            // Let the UI settle first; the state guard prevents a late
            // registration if the user pauses or ends during this short delay.
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (state == AppState.RECORDING) registerSensors();
                }
            }, 450L);
        } else {
            registerSensors();
            updateKeepScreenOn();
            refreshRecordingStateUi();
        }
    }

    private void refreshRecordingStateUi() {
        if (roundLayout) { renderRoundRecording(false); return; }
        if (recordingPager == null
                || controlStateText == null || pauseResumeButton == null) {
            renderState();
            return;
        }
        handler.removeCallbacks(timerRunnable);
        if (roundLayout) {
            boolean paused = state == AppState.PAUSED;
            controlStateText.setText(paused
                    ? "已暂停" : "运动记录进行中");
            controlStateText.setTextColor(paused ? COLOR_ACCENT : COLOR_POSITIVE);
            // Keep the same background drawable on X2. Replacing a button
            // background while this page is visible can make OPPO's round
            // compositor temporarily drop the rest of the ViewFlipper layer.
            pauseResumeButton.setText(
                    paused ? getString(R.string.resume) : getString(R.string.pause));
            pauseResumeButton.setContentDescription(
                    paused ? "继续本局" : "暂停本局");
            invalidateRecordingPagerFrames();
            handler.postDelayed(timerRunnable, 500L);
            return;
        }
        // Some compositors can leave sibling buttons unpainted after changing a button
        // background in-place. Recreate the square recording tree so pause and
        // resume always produce a complete compositor damage region.
        renderRecording();
    }

    private void confirmEndSaveChoice() {
        if (roundLayout) { showRoundEndChoice(); return; }
        if (state != AppState.RECORDING && state != AppState.PAUSED) return;
        final int myScore = metrics.getMyScore();
        final int opponentScore = metrics.getOpponentScore();
        String message = "比分 " + myScore + " : " + opponentScore;
        if (!SessionSavePolicy.shouldAutoSave(myScore, opponentScore)) {
            message += "\n0:0 默认不保存，也可以手动选择保存";
        }
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(
                dp(WatchUiLayout.dialogHorizontalInsetDp(roundLayout, 12)),
                dp(WatchUiLayout.dialogVerticalInsetDp(roundLayout, 10)),
                dp(WatchUiLayout.dialogHorizontalInsetDp(roundLayout, 12)),
                dp(WatchUiLayout.dialogVerticalInsetDp(roundLayout, 10)));
        panel.setGravity(Gravity.CENTER);
        panel.setBackgroundColor(COLOR_BACKGROUND);
        TextView title = text("保存本局记录？", roundLayout ? 19 : 20,
                COLOR_TEXT, Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        panel.addView(title, fullWidthWrap());
        TextView detail = text(message, roundLayout ? 14 : 16,
                COLOR_MUTED, Gravity.CENTER);
        detail.setPadding(0, dp(5), 0, dp(7));
        panel.addView(detail, fullWidthWrap());

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = actionButton("取消", false);
        Button discard = actionButton("不保存", false);
        Button save = actionButton("保存", true);
        for (Button button : new Button[] { cancel, discard, save }) {
            button.setMinHeight(0);
            button.setTextSize(14);
            button.setPadding(0, 0, 0, 0);
        }
        actions.addView(cancel, weightedWithMargins(1.0f, 0, 0, 3, 0));
        actions.addView(discard, weightedWithMargins(1.0f, 3, 0, 3, 0));
        actions.addView(save, weightedWithMargins(1.0f, 3, 0, 0, 0));
        LinearLayout.LayoutParams actionParams = fullWidthWithMargins(0, 0, 0, 0);
        actionParams.height = dp(38);
        panel.addView(actions, actionParams);

        final Dialog dialog = createFullScreenWatchDialog(panel);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dialog.dismiss(); }
        });
        discard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                dialog.dismiss();
                finishAfterSaveChoice(false);
            }
        });
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                dialog.dismiss();
                finishAfterSaveChoice(true);
            }
        });
        showWatchDialog(dialog, panel);
    }

    private void finishAfterSaveChoice(boolean saveRecord) {
        finishSession(saveRecord, false);
    }

    private void finishSession(boolean saveRecord, boolean nextSession) {
        if (state != AppState.RECORDING && state != AppState.PAUSED) return;
        long elapsedNow = SystemClock.elapsedRealtime();
        metrics.finish(elapsedNow);
        unregisterSensors();
        String saveError = null;
        if (sessionStore != null) {
            try {
                if (saveRecord) {
                    sessionStore.complete(metrics.snapshot(elapsedNow), System.currentTimeMillis());
                } else {
                    sessionStore.discard(this);
                }
            } catch (IOException exception) {
                saveError = safeMessage(exception);
            }
        }
        lastSessionSaved = saveRecord && saveError == null;
        state = AppState.SUMMARY;
        syncUiState = SyncUiState.NOT_TRIED;
        updateKeepScreenOn();
        renderState();
        if (saveError != null) {
            showMessage("会话处理不完整：" + saveError, Toast.LENGTH_LONG);
        }
        if (nextSession) {
            startNextGame();
            showMessage(saveRecord && saveError == null ? "本局已保存，下一局校准中"
                            : "本局未保存，下一局校准中", Toast.LENGTH_SHORT);
        }
    }

    private void startNewSession() {
        unregisterSensors();
        handler.removeCallbacksAndMessages(null);
        state = AppState.IDLE;
        detector = null;
        metrics = new SessionMetrics();
        sessionStore = null;
        syncUiState = SyncUiState.NOT_TRIED;
        recordingPage = 0;
        historyVisible = false;
        latestHeartRate = 0;
        heartRateRegistrationFailed = false;
        updateKeepScreenOn();
        if (this instanceof WorkoutActivity) {
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            super.finish();
            return;
        }
        renderState();
    }

    private void startNextGame() {
        if (!canStartWorkoutNow()) return;
        unregisterSensors();
        handler.removeCallbacksAndMessages(null);
        state = AppState.IDLE;
        detector = null;
        metrics = new SessionMetrics();
        sessionStore = null;
        syncUiState = SyncUiState.NOT_TRIED;
        recordingPage = 0;
        historyVisible = false;
        latestHeartRate = 0;
        heartRateRegistrationFailed = false;
        startCountdown();
    }

    private void incrementScore(boolean mine) {
        if (state != AppState.RECORDING && state != AppState.PAUSED) {
            return;
        }
        if (mine) {
            metrics.incrementMyScore();
        } else {
            metrics.incrementOpponentScore();
        }
        updateScoreButtons();
    }

    private void decrementScore(boolean mine) {
        if (state != AppState.RECORDING && state != AppState.PAUSED) {
            return;
        }
        if (mine) {
            metrics.decrementMyScore();
        } else {
            metrics.decrementOpponentScore();
        }
        updateScoreButtons();
    }

    private void registerSensors() {
        unregisterSensors();
        accelerationReceiptMs = heartReceiptMs = Long.MIN_VALUE;
        hasGyroscopeSample = false;
        latestGyroscope[0] = 0.0f;
        latestGyroscope[1] = 0.0f;
        latestGyroscope[2] = 0.0f;
        if (sensorManager == null) {
            return;
        }
        boolean registered = false;
        if (accelerometer != null) {
            registered |= sensorManager.registerListener(
                    this, accelerometer, 10_000);
        }
        if (gyroscope != null) {
            registered |= sensorManager.registerListener(
                    this, gyroscope, 10_000);
        }
        if ((heartRateSensor != null || vendorHeartRateSensor != null)
                && checkSelfPermission(Manifest.permission.BODY_SENSORS)
                == PackageManager.PERMISSION_GRANTED) {
            boolean heartRegistered = false;
            try {
                // Prefer Android's processed heart-rate channel. This is the public
                // BPM stream closest to OPPO Health/Workout output; PPG_HRM is a
                // vendor payload whose slots are not a stable final-BPM contract.
                if (heartRateSensor != null) {
                    heartRegistered |= sensorManager.registerListener(
                            this, heartRateSensor, SensorManager.SENSOR_DELAY_NORMAL);
                } else if (vendorHeartRateSensor != null) {
                    heartRegistered |= sensorManager.registerListener(
                            this, vendorHeartRateSensor, SensorManager.SENSOR_DELAY_NORMAL);
                }
                registered |= heartRegistered;
                heartRateRegistrationFailed = !heartRegistered;
            } catch (SecurityException exception) {
                heartRateRegistrationFailed = true;
            }
        }
        sensorsRegistered = registered;
    }

    private void unregisterSensors() {
        if (sensorManager != null && sensorsRegistered) {
            sensorManager.unregisterListener(this);
        }
        sensorsRegistered = false;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            copyVector(event.values, latestGyroscope);
            latestGyroscopeTimestampNs = event.timestamp;
            latestGyroscopeReceiptElapsedNs = SystemClock.elapsedRealtimeNanos();
            hasGyroscopeSample = true;
            return;
        }
        if (event.sensor.getType() == Sensor.TYPE_HEART_RATE
                || event.sensor == vendorHeartRateSensor) {
            int heartRate = event.sensor == vendorHeartRateSensor
                    ? HeartRateParser.extractVendorPpg(event.values)
                    : HeartRateParser.extractStandard(event.values);
            if (heartRate > 0) {
                android.util.Log.i("PickleWatchHeart",
                        "accepted bpm=" + heartRate
                                + " source=" + event.sensor.getStringType()
                                + " accuracy=" + event.accuracy);
                heartReceiptMs = SystemClock.elapsedRealtime();
                latestHeartRate = heartRate;
                if (state == AppState.RECORDING) {
                    metrics.addHeartRate(heartRate);
                }
                updateHeartRateDisplay();
            }
            return;
        }
        if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) {
            return;
        }

        accelerationReceiptMs = SystemClock.elapsedRealtime();
        copyVector(event.values, latestAcceleration);
        if (state == AppState.COUNTDOWN && detector != null) {
            detector.addCalibrationSample(
                    latestAcceleration[0], latestAcceleration[1], latestAcceleration[2],
                    latestGyroscope[0], latestGyroscope[1], latestGyroscope[2]);
            return;
        }
        if (state != AppState.RECORDING || detector == null) {
            return;
        }

        long nowElapsedNs = SystemClock.elapsedRealtimeNanos();
        boolean sensorPairAccepted = gyroscope != null
                && SensorPairingPolicy.shouldPair(event.timestamp,
                latestGyroscopeTimestampNs, latestGyroscopeReceiptElapsedNs,
                nowElapsedNs, hasGyroscopeSample);
        if (sensorPairAccepted) {
            acceptedSensorPairCount++;
            SwingDetector.Result result = detector.update(
                    event.timestamp,
                    latestAcceleration[0], latestAcceleration[1], latestAcceleration[2],
                    latestGyroscope[0], latestGyroscope[1], latestGyroscope[2]);
            if (result.isSwing()) {
                // Keep metrics on the same clock domain as SystemClock.elapsedRealtime().
                long swingElapsedRealtimeMs = nowElapsedNs / 1_000_000L;
                double estimatedSpeedKmh = SessionMetrics.estimateBallSpeedKmh(
                        result.getFilteredGyroscope(),
                        result.getFilteredAcceleration());
                metrics.addSwing(
                        result.getSwingClass(),
                        result.getIntensity(),
                        swingElapsedRealtimeMs,
                        estimatedSpeedKmh);
                updateRecordingValues();
            }
        } else if (gyroscope != null && hasGyroscopeSample) {
            rejectedSensorPairCount++;
            if (rejectedSensorPairCount == 1L || rejectedSensorPairCount % 200L == 0L) {
                long receiptAgeMs = latestGyroscopeReceiptElapsedNs == Long.MIN_VALUE
                        ? Long.MAX_VALUE
                        : (nowElapsedNs - latestGyroscopeReceiptElapsedNs) / 1_000_000L;
                android.util.Log.w("PickleWatchSensors",
                        "sensor pair rejected accepted=" + acceptedSensorPairCount
                                + " rejected=" + rejectedSensorPairCount
                                + " accelTs=" + event.timestamp
                                + " gyroTs=" + latestGyroscopeTimestampNs
                                + " receiptAgeMs=" + receiptAgeMs
                                + " round=" + roundLayout);
            }
        }
    }


    private void updateHeartRateDisplay() {
        if (roundLayout) {
            if (state == AppState.RECORDING || state == AppState.PAUSED) renderRoundRecording(false);
            return;
        }
        if (heartText != null && latestHeartRate > 0) {
            heartText.setText(latestHeartRate + " bpm");
        }
        if (sensorStatusView != null) sensorStatusView.invalidate();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        if (accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
            unreliableSensorCount++;
            if (sensorStatusView != null) {
                sensorStatusView.refresh();
            }
        }
    }

    private void renderState() {
        handler.removeCallbacks(timerRunnable);
        switch (state) {
            case COUNTDOWN:
                renderCountdown();
                break;
            case RECORDING:
            case PAUSED:
                renderRecording();
                break;
            case SUMMARY:
                renderSummary();
                break;
            case IDLE:
            default:
                if (historyVisible) renderHistory();
                else renderIdle();
                break;
        }
        applySystemBackPolicy();
        updatePullListener();
    }

    private void renderIdle() {
        handler.removeCallbacks(idleSyncRefresh);
        if (syncInProgress()) handler.postDelayed(idleSyncRefresh, 500L);
        if (roundLayout) {
            renderRoundIdle();
            return;
        }
        LinearLayout content = verticalContent();
        content.setPadding(dp(roundLayout ? 24 : 8), dp(roundLayout ? 14 : 8),
                dp(roundLayout ? 24 : 8), dp(roundLayout ? 14 : 8));
        content.setGravity(roundLayout ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL);

        TextView title = text("匹克球", 24, COLOR_TEXT, Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, fullWidthWithMargins(0, 0, 0, roundLayout ? 2 : 8));
        // Put the primary action near the physical middle while leaving the
        // secondary actions inside the safe area on both watch shapes.
        addSpacer(content, 32);

        Button start = actionButton(getString(R.string.start), true);
        start.setMinHeight(0);
        start.setTextSize(22);
        start.setContentDescription("开始三秒校准并记录");
        start.setEnabled(!syncInProgress());
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestStart();
            }
        });
        LinearLayout.LayoutParams startParams = fullWidthWithMargins(
                0, 0, 0, roundLayout ? 4 : 8);
        startParams.height = dp(roundLayout ? 48 : 52);
        content.addView(start, startParams);

        final int pendingCount = SessionStore.listPending(this).size();
        Button history = actionButton(
                pendingCount == 0 ? "查看记录  ＞" : "查看记录（" + pendingCount + "） ＞",
                false);
        history.setMinHeight(0);
        history.setTextSize(16);
        history.setContentDescription("查看手表中尚未同步的运动记录，共 " + pendingCount + " 条");
        history.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                historyVisible = true;
                renderState();
            }
        });
        LinearLayout.LayoutParams historyParams = fullWidthWithMargins(
                0, 0, 0, roundLayout ? 3 : 8);
        historyParams.height = dp(roundLayout ? 36 : 42);
        content.addView(history, historyParams);

        Button settings = new Button(this);
        settings.setAllCaps(false);
        settings.setText("设置  ＞");
        settings.setTextColor(COLOR_MUTED);
        settings.setTextSize(16);
        settings.setGravity(Gravity.CENTER);
        settings.setMinHeight(0);
        settings.setPadding(dp(8), 0, dp(8), 0);
        settings.setBackgroundResource(R.drawable.bg_secondary);
        settings.setContentDescription("设置左右手和系统蓝牙配对");
        settings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showSettingsDialog();
            }
        });
        LinearLayout.LayoutParams settingsParams = fullWidthWithMargins(0, 0, 0, 0);
        settingsParams.height = dp(roundLayout ? 34 : 38);
        content.addView(settings, settingsParams);


        setContentView(content);
    }

    private String displayedHomeClock;
    private int homePendingCount;

    private void refreshHomeClock() {
        if (activityDestroyed || !roundLayout || state != AppState.IDLE || historyVisible
                || roundDialogView != null || roundView == null || !hasWindowFocus()) return;
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power != null && !power.isInteractive()) return;
        String clock = roundClock();
        if (!clock.equals(displayedHomeClock)) renderRoundHome(clock);
    }

    private void renderRoundIdle() {
        homePendingCount = SessionStore.listPending(this).size();
        renderRoundHome(roundClock());
    }

    private void renderRoundHome(String clock) {
        displayedHomeClock = clock;
        setRoundPage(WatchRoundPages.home(clock, rightHanded, homePendingCount,
                getResources().getDisplayMetrics().widthPixels
                        / (double) getResources().getDisplayMetrics().density, syncInProgress()));
    }

    private void renderHistory() {
        if (roundLayout) { renderRoundHistory(); return; }
        LinearLayout root = verticalContent();
        root.setPadding(dp(roundLayout ? 22 : 10), dp(roundLayout ? 16 : 6),
                dp(roundLayout ? 22 : 10), dp(roundLayout ? 12 : 6));

        Button back = new Button(this);
        back.setAllCaps(false);
        back.setText("‹  未同步记录");
        back.setTextSize(20);
        back.setTextColor(COLOR_TEXT);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setGravity(Gravity.CENTER);
        back.setMinHeight(0);
        back.setPadding(dp(4), 0, dp(4), 0);
        back.setBackgroundColor(Color.TRANSPARENT);
        back.setContentDescription("返回匹克球主页");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                historyVisible = false;
                renderState();
            }
        });
        LinearLayout.LayoutParams backParams = fullWidthWithMargins(0, 0, 0, 2);
        backParams.height = dp(34);
        root.addView(back, backParams);

        final List<PendingSessionRepository.Record> records = SessionStore.listPending(this);
        String historyStatus = records.isEmpty() ? "暂无未同步记录"
                : batchSyncing
                ? "正在批量同步 " + (batchSyncCompleted + batchSyncFailed) + " / " + batchSyncTotal
                        + (batchSyncAttempt > 1 ? " · 重试 " + batchSyncAttempt : "")
                : !lastBatchFailure.isEmpty() ? lastBatchFailure
                : records.size() + " 条待同步";
        TextView explanation = text(historyStatus, 11,
                records.isEmpty() ? COLOR_MUTED : COLOR_ACCENT, Gravity.CENTER);
        root.addView(explanation, fullWidthWithMargins(0, 0, 0, 5));

        if (!records.isEmpty()) {
            Button syncAll = actionButton(batchSyncing
                    ? "正在同步 " + (batchSyncCompleted + batchSyncFailed) + " / " + batchSyncTotal
                        + (batchSyncAttempt > 1 ? " · 重试 " + batchSyncAttempt : "")
                    : "同步全部（" + records.size() + "）", true);
            syncAll.setTextSize(16);
            syncAll.setMinHeight(0);
            syncAll.setEnabled(!batchSyncing);
            syncAll.setAlpha(batchSyncing ? 0.55f : 1.0f);
            syncAll.setContentDescription("一次连接打包同步待同步记录，保留每局详情");
            syncAll.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { requestBatchSync(); }
            });
            LinearLayout.LayoutParams allParams = fullWidthWithMargins(0, 0, 0, 6);
            allParams.height = dp(44);
            root.addView(syncAll, allParams);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, 0, 0,
                dp(WatchUiLayout.historyBottomInsetDp(roundLayout)));
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        if (records.isEmpty()) {
            TextView empty = text("暂无未同步记录",
                    15, COLOR_MUTED, Gravity.CENTER);
            rows.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            SimpleDateFormat dateFormat = new SimpleDateFormat("MM/dd  HH:mm", Locale.CHINA);
            for (final PendingSessionRepository.Record record : records) {
                long displayTime = record.startedAtMs > 0L
                        ? record.startedAtMs : record.file.lastModified();
                long minutes = Math.max(0L, (record.activeMs + 30000L) / 60000L);
                String heart = record.heartRateAverage > 0
                        ? " · 心率 " + record.heartRateAverage : "";
                Button row = actionButton(
                        dateFormat.format(new Date(displayTime))
                                + "    比分 " + record.scoreUs + ":" + record.scoreOpponent
                                + "\n挥拍 " + record.swings + " · " + minutes + " min" + heart
                                + "\n点按同步 · 长按删除",
                        false);
                row.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
                row.setTextSize(13);
                row.setMinHeight(0);
                row.setPadding(dp(12), dp(4), dp(8), dp(4));
                row.setContentDescription("未同步记录 " + record.id
                        + "，点按同步，长按删除");
                row.setEnabled(!batchSyncing);
                row.setAlpha(batchSyncing ? 0.55f : 1.0f);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        requestSummaryFileSync(record.file, record.id, true);
                    }
                });
                row.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View view) {
                        if (batchSyncing) return true;
                        showMessage("请在确认框中选择是否删除", Toast.LENGTH_SHORT);
                        showDeleteHistoryConfirmation(record);
                        return true;
                    }
                });
                LinearLayout.LayoutParams rowParams = fullWidthWithMargins(0, 0, 0, 5);
                rowParams.height = dp(roundLayout ? 72 : 78);
                rows.addView(row, rowParams);
            }
        }
        scroll.addView(rows, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        setContentView(root);
    }

    private void showDeleteHistoryConfirmation(final PendingSessionRepository.Record record) {
        if (roundLayout) { showRoundDeleteConfirmation(record); return; }
        if (record == null || !historyVisible || state != AppState.IDLE) return;
        new AlertDialog.Builder(this)
                .setTitle("删除这条运动记录？")
                .setMessage("比分 " + record.scoreUs + ":" + record.scoreOpponent
                        + " · 挥拍 " + record.swings
                        + "\n只删除手表本地记录，手机中已同步的数据不受影响。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        try {
                            if (!SessionStore.deleteManually(MainActivity.this, record.id)) {
                                showMessage("记录不存在或无法删除", Toast.LENGTH_LONG);
                            } else {
                                showMessage("手表记录已删除", Toast.LENGTH_SHORT);
                            }
                        } catch (IOException error) {
                            showMessage("删除失败，记录已保留", Toast.LENGTH_LONG);
                        }
                        if (historyVisible && state == AppState.IDLE) renderHistory();
                    }
                })
                .show();
    }

    private void renderCountdown() {
        if (roundLayout) {
            setRoundPage(WatchRoundPages.countdown(countdownNumber, rightHanded,
                    getResources().getDisplayMetrics().widthPixels / (double) getResources().getDisplayMetrics().density));
            return;
        }
        LinearLayout content = verticalContent();
        content.setGravity(Gravity.CENTER);
        if (roundLayout) {
            content.setPadding(dp(28), dp(20), dp(28), dp(20));
        }

        TextView label = text("校准中", roundLayout ? 20 : 22,
                COLOR_ACCENT, Gravity.CENTER);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(label, fullWidthWithMargins(0, 12, 0, 0));

        countdownText = text(Integer.toString(countdownNumber),
                roundLayout ? 82 : 96, COLOR_TEXT, Gravity.CENTER);
        countdownText.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(countdownText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        TextView instruction = text(
                (rightHanded ? "右手" : "左手") + "自然下垂\n保持静止，准备挥拍",
                roundLayout ? 16 : 18, COLOR_TEXT, Gravity.CENTER);
        instruction.setLineSpacing(0.0f, 1.2f);
        content.addView(instruction, fullWidthWithMargins(0, 0, 0, 18));
        setContentView(content);
    }

    private void renderRecording() {
        if (roundLayout) { renderRoundRecording(true); return; }
        recordingPager = new RecordingPager();
        recordingPager.setBackgroundColor(COLOR_BACKGROUND);

        LinearLayout infoPage = verticalContent();
        // X2 is 466x466 at density 2 (233dp). Use the circle width at each row
        // instead of forcing the whole page into one portrait-like column.
        infoPage.setPadding(
                dp(WatchUiLayout.recordingHorizontalInsetDp(roundLayout)),
                dp(roundLayout ? 18 : 4),
                dp(WatchUiLayout.recordingHorizontalInsetDp(roundLayout)),
                dp(4));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBaselineAligned(false);
        timeText = text("00:00", roundLayout ? 22 : 24,
                COLOR_TEXT, Gravity.CENTER);
        timeText.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(timeText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1.7f));

        sensorStatusView = null;

        heartText = text("-- bpm", roundLayout ? 10 : 11,
                COLOR_POSITIVE, Gravity.CENTER);
        header.addView(heartText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.8f));
        systemTimeText = text(
                WatchUiFormat.systemTime(
                        System.currentTimeMillis(), TimeZone.getDefault()),
                10, COLOR_MUTED, Gravity.CENTER);
        systemTimeText.setTypeface(Typeface.DEFAULT_BOLD);
        systemTimeText.setContentDescription("系统时间");
        header.addView(systemTimeText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.65f));
        LinearLayout.LayoutParams headerParams = fullWidthWithMargins(
                roundLayout ? 18 : 0, 0, roundLayout ? 18 : 0, 2);
        headerParams.height = dp(30);
        infoPage.addView(header, headerParams);

        LinearLayout totalBlock = new LinearLayout(this);
        totalBlock.setOrientation(LinearLayout.VERTICAL);
        totalBlock.setGravity(Gravity.CENTER);
        TextView totalLabel = text("总挥拍", roundLayout ? 12 : 13, COLOR_MUTED, Gravity.CENTER);
        totalBlock.addView(totalLabel, fullWidthWithMargins(0, 0, 0, 0));
        totalSwingText = text("0", roundLayout ? 64 : 72, COLOR_TEXT, Gravity.CENTER);
        totalSwingText.setTypeface(Typeface.DEFAULT_BOLD);
        totalSwingText.setShadowLayer(dp(5), 0, 0, Color.argb(90, 223, 255, 63));
        totalBlock.addView(totalSwingText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        LinearLayout.LayoutParams totalParams = fullWidthWithMargins(0, 0, 0, 2);
        totalParams.height = 0;
        totalParams.weight = roundLayout ? 1.15f : 1.35f;
        infoPage.addView(totalBlock, totalParams);

        LinearLayout scores = new LinearLayout(this);
        scores.setOrientation(LinearLayout.HORIZONTAL);
        myScoreButton = scoreButton(true);
        opponentScoreButton = scoreButton(false);
        scores.addView(myScoreButton, weightedWithMargins(1.0f, 0, 0, 3, 0));
        scores.addView(opponentScoreButton, weightedWithMargins(1.0f, 3, 0, 0, 0));
        LinearLayout.LayoutParams scoreParams = fullWidthWithMargins(0, 0, 0, 3);
        if (roundLayout) {
            scoreParams.height = dp(58);
        } else {
            scoreParams.height = 0;
            scoreParams.weight = 1.15f;
        }
        infoPage.addView(scores, scoreParams);

        LinearLayout metricsTop = new LinearLayout(this);
        metricsTop.setOrientation(LinearLayout.HORIZONTAL);
        cadenceText = metricTile(metricsTop, "节奏", "次/分", "0.0", false);
        intensityText = metricTile(metricsTop, "强度", "分", "0.0", false);
        LinearLayout metricsBottom = new LinearLayout(this);
        metricsBottom.setOrientation(LinearLayout.HORIZONTAL);
        speedText = metricTile(metricsBottom, "球速", "km/h", "0", true);
        swingsText = metricTile(metricsBottom, "挥拍", "次", "0", false);
        LinearLayout metricsLayout = new LinearLayout(this);
        metricsLayout.setOrientation(LinearLayout.VERTICAL);
        metricsLayout.addView(metricsTop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        metricsLayout.addView(metricsBottom, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        LinearLayout.LayoutParams metricsParams = fullWidthWithMargins(0, 0, 0, 2);
        metricsParams.height = 0;
        metricsParams.weight = roundLayout ? 1.05f : 1.2f;
        infoPage.addView(metricsLayout, metricsParams);

        classText = text("", 11, COLOR_MUTED, Gravity.CENTER);
        classText.setMaxLines(2);
        LinearLayout.LayoutParams classParams = fullWidthWithMargins(0, 0, 0, 0);
        if (roundLayout) {
            classParams.height = dp(40);
        } else {
            classParams.height = 0;
            classParams.weight = 0.55f;
        }
        infoPage.addView(classText, classParams);
        View infoIndicator = pageIndicator(0);
        LinearLayout.LayoutParams infoIndicatorParams = fullWidthWithMargins(0, 0, 0, 0);
        infoIndicatorParams.height = dp(roundLayout ? 20 : 25);
        infoPage.addView(infoIndicator, infoIndicatorParams);

        LinearLayout controlPage = verticalContent();
        controlPage.setGravity(Gravity.CENTER_HORIZONTAL);
        int controlHorizontalInset =
                WatchUiLayout.controlHorizontalInsetDp(roundLayout);
        controlPage.setPadding(dp(controlHorizontalInset), dp(roundLayout ? 18 : 4),
                dp(controlHorizontalInset), dp(4));
        TextView controlTitle = text("本局控制", roundLayout ? 20 : 21,
                COLOR_TEXT, Gravity.CENTER);
        controlTitle.setTypeface(Typeface.DEFAULT_BOLD);
        controlPage.addView(controlTitle, fullWidthWithMargins(0, 0, 0, 2));
        controlStateText = text(
                state == AppState.PAUSED ? "已暂停" : "运动记录进行中",
                roundLayout ? 11 : 12,
                state == AppState.PAUSED ? COLOR_ACCENT : COLOR_POSITIVE,
                Gravity.CENTER);
        controlPage.addView(controlStateText, fullWidthWithMargins(0, 0, 0, 2));
        pauseResumeButton = actionButton(
                state == AppState.RECORDING ? getString(R.string.pause)
                        : getString(R.string.resume),
                roundLayout || state == AppState.PAUSED);
        pauseResumeButton.setTextSize(20);
        pauseResumeButton.setContentDescription(
                state == AppState.RECORDING ? "暂停本局" : "继续本局");
        pauseResumeButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                recordingPage = 1;
                if (state == AppState.RECORDING) {
                    pauseSession();
                } else {
                    resumeSession();
                }
            }
        });
        LinearLayout.LayoutParams pauseParams = fullWidthWithMargins(0, 0, 0, 3);
        if (roundLayout) {
            pauseParams.height = dp(42);
        } else {
            pauseParams.height = 0;
            pauseParams.weight = 1.0f;
        }
        controlPage.addView(pauseResumeButton, pauseParams);

        HoldProgressButton nextGame = new HoldProgressButton(this);
        nextGame.setLabel("下一局");
        nextGame.setTextSizeSp(19);
        nextGame.configure(Color.rgb(32, 33, 36), COLOR_TEXT,
                Color.rgb(75, 77, 82), COLOR_ACCENT);
        nextGame.setOnHoldCancelledListener(new HoldProgressButton.OnHoldCancelledListener() {
            @Override
            public void onHoldCancelled(HoldProgressButton button) {
                showMessage("请按住至边框进度完成", Toast.LENGTH_SHORT);
            }
        });
        nextGame.setOnHoldCompleteListener(new HoldProgressButton.OnHoldCompleteListener() {
            @Override
            public void onHoldComplete(HoldProgressButton button) {
                boolean saveRecord = SessionSavePolicy.shouldAutoSave(
                        metrics.getMyScore(), metrics.getOpponentScore());
                finishSession(saveRecord, true);
            }
        });
        LinearLayout.LayoutParams nextGameParams = fullWidthWithMargins(0, 0, 0, 3);
        if (roundLayout) {
            nextGameParams.height = dp(42);
        } else {
            nextGameParams.height = 0;
            nextGameParams.weight = 1.0f;
        }
        controlPage.addView(nextGame, nextGameParams);

        HoldProgressButton end = new HoldProgressButton(this);
        end.setLabel("结束");
        end.setTextSizeSp(19);
        end.configure(Color.rgb(35, 14, 14), COLOR_DANGER,
                Color.rgb(100, 48, 45), COLOR_DANGER);
        end.setOnHoldCancelledListener(new HoldProgressButton.OnHoldCancelledListener() {
            @Override
            public void onHoldCancelled(HoldProgressButton button) {
                showMessage("请按住至边框进度完成", Toast.LENGTH_SHORT);
            }
        });
        end.setOnHoldCompleteListener(new HoldProgressButton.OnHoldCompleteListener() {
            @Override
            public void onHoldComplete(HoldProgressButton button) {
                confirmEndSaveChoice();
            }
        });
        LinearLayout.LayoutParams endParams = fullWidthWithMargins(0, 0, 0, 3);
        if (roundLayout) {
            endParams.height = dp(42);
        } else {
            endParams.height = 0;
            endParams.weight = 1.0f;
        }
        controlPage.addView(end, endParams);

        View controlIndicator = pageIndicator(1);
        LinearLayout.LayoutParams controlIndicatorParams = fullWidthWithMargins(0, 0, 0, 0);
        controlIndicatorParams.height = dp(roundLayout ? 20 : 25);
        controlPage.addView(controlIndicator, controlIndicatorParams);

        recordingPager.addView(infoPage, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        recordingPager.addView(controlPage, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        recordingPager.setDisplayedChild(recordingPage);
        setContentView(recordingPager);
        updateRecordingValues();
        // The square-layout compositor occasionally keeps the previous
        // ViewFlipper damage region when pause/resume replaces the page tree.
        // Explicitly dirty every new child after layout so the hold buttons,
        // page dots, and header are painted in the same frame.
        invalidateRecordingPagerFrames();
        if (state == AppState.RECORDING || state == AppState.PAUSED) {
            handler.postDelayed(timerRunnable, 500L);
        }
    }

    private void renderSummary() {
        renderWatchSummary();
    }

    private void renderWatchSummary() {
        if (roundLayout) { renderRoundSummary(); return; }
        LinearLayout content = verticalContent();
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(roundLayout ? 24 : 10), dp(roundLayout ? 14 : 10),
                dp(roundLayout ? 24 : 10),
                dp(WatchUiLayout.summaryBottomInsetDp(roundLayout)));

        TextView title = text(lastSessionSaved ? "本局已保存" : "本局总结",
                23, COLOR_ACCENT, Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleParams = fullWidthWithMargins(0, 0, 0, 8);
        titleParams.height = dp(34);
        content.addView(title, titleParams);

        long now = SystemClock.elapsedRealtime();
        addWatchSummarySection(content, "比分与时长", String.format(Locale.CHINA,
                "我方 %s   :   %s 对方\n运动时长  %s",
                WatchUiFormat.compactCount(metrics.getMyScore()),
                WatchUiFormat.compactCount(metrics.getOpponentScore()),
                formatDuration(metrics.getActiveDurationMs(now))),
                17, true);
        addWatchSummarySection(content, "运动表现", String.format(Locale.CHINA,
                "挥拍  %s 次\n节奏  %s 次/分\n平均强度  %s 分\n平均球速  %s km/h",
                WatchUiFormat.compactCount(metrics.getSwingCount()),
                WatchUiFormat.compactDecimal(metrics.getCadencePerMinute(now)),
                WatchUiFormat.compactDecimal(metrics.getAverageIntensity()),
                WatchUiFormat.speed(metrics.getAverageEstimatedSpeedKmh())),
                14, false);
        addWatchSummarySection(content, "回合与分类", String.format(Locale.CHINA,
                "回合  %s 个  ·  最长 %s 拍\n"
                        + "正手  %s  ·  反手 %s  ·  其他 %s",
                WatchUiFormat.compactCount(metrics.getRallyCount()),
                WatchUiFormat.compactCount(metrics.getLongestRallySwingCount()),
                WatchUiFormat.compactCount(metrics.getForehandCount()),
                WatchUiFormat.compactCount(metrics.getBackhandCount()),
                WatchUiFormat.compactCount(metrics.getOtherCount())),
                14, false);
        addWatchSummarySection(content, "心率与热量", String.format(Locale.CHINA,
                "平均心率  %s bpm\n最高心率  %s bpm\n估算热量  %s kcal",
                heartValue(metrics.getAverageHeartRate()),
                heartValue(metrics.getMaxHeartRate()),
                WatchUiFormat.compactDecimal(metrics.getEstimatedCalories(now))),
                14, false);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        Button home = actionButton("回到主页", false);
        home.setContentDescription("结束总结并回到匹克球主页");
        home.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startNewSession();
            }
        });
        Button again = actionButton("新一局", true);
        again.setContentDescription("立即校准并开始新一局记录");
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startNextGame();
            }
        });
        for (Button button : new Button[]{home, again}) {
            button.setMinHeight(0);
            button.setTextSize(15);
            button.setSingleLine(true);
            button.setPadding(dp(4), 0, dp(4), 0);
        }
        actions.addView(home, weightedWithMargins(1.0f, 0, 0, 3, 0));
        actions.addView(again, weightedWithMargins(1.0f, 3, 0, 0, 0));
        LinearLayout.LayoutParams actionParams = fullWidthWithMargins(0, 0, 0, 0);
        actionParams.height = dp(48);
        content.addView(actions, actionParams);
        updateSyncUi();

        setScrollableContent(content);
    }

    private void requestSessionSync(boolean showToast) {
        if (!canSyncNow()) return;
        String[] missingBle = missingBlePermissions();
        if (missingBle.length > 0) {
            pendingSyncAfterBlePermission = true;
            requestPermissions(missingBle, REQUEST_BLE_SYNC);
            return;
        }
        if (sessionStore == null) {
            syncUiState = SyncUiState.FAILED;
            updateSyncUi();
            return;
        }
        syncSummaryFile(
                sessionStore.getJsonFile(), sessionStore.getSessionId(), showToast);
    }

    private void requestSummaryFileSync(
            File summaryFile, String sessionId, boolean showToast) {
        if (!canSyncNow()) return;
        String[] missingBle = missingBlePermissions();
        if (missingBle.length > 0) {
            pendingSummaryFileAfterBlePermission = summaryFile;
            pendingSummaryIdAfterBlePermission = sessionId;
            pendingSummaryToastAfterBlePermission = showToast;
            requestPermissions(missingBle, REQUEST_BLE_SYNC);
            return;
        }
        syncSummaryFile(summaryFile, sessionId, showToast);
    }

    private void syncSummaryFile(
            File summaryFile, final String sessionId, final boolean showToast) {
        syncSummaryFile(summaryFile, sessionId, showToast, null);
    }

    private void syncSummaryFile(
            File summaryFile, final String sessionId, final boolean showToast,
            final SyncCompletion completion) {
        if (!canSyncNow()) return;
        if (summaryFile == null || !summaryFile.isFile()) {
            syncUiState = SyncUiState.FAILED;
            updateSyncUi();
            if (showToast) {
                showMessage("找不到上次会话汇总", Toast.LENGTH_LONG);
            }
            if (completion != null) completion.onFinished(false, true, false, "找不到待同步记录");
            return;
        }
        if (state == AppState.SUMMARY
                && sessionStore != null
                && sessionId.equals(sessionStore.getSessionId())) {
            syncUiState = SyncUiState.SYNCING;
            updateSyncUi();
        }
        handler.post(displayDeadline);
        BleSyncManager.get(this).sync(
                summaryFile,
                sessionId,
                new BleSyncManager.Callback() {
                    @Override
                    public void onComplete(BleSyncResult result) {
                        boolean currentSummary = state == AppState.SUMMARY
                                && sessionStore != null
                                && sessionId.equals(sessionStore.getSessionId());
                        if (result.state == BleSyncResult.State.IN_PROGRESS) {
                            if (currentSummary) {
                                syncUiState = SyncUiState.SYNCING;
                                updateSyncUi();
                            }
                            if (showToast || !currentSummary && completion == null) {
                                showMessage(result.message, Toast.LENGTH_SHORT);
                            }
                            if (completion != null) {
                                completion.onFinished(false, false, true, "蓝牙同步任务正在忙，请稍后重试");
                            }
                            return;
                        }
                        lastSyncFailure = result.isSuccess() ? "" : result.message;
                        boolean cleanupSucceeded = false;
                        if (result.isSuccess()) {
                            try {
                                cleanupSucceeded = SessionStore.deleteAcknowledged(
                                        MainActivity.this, sessionId);
                            } catch (IOException ignored) {
                                cleanupSucceeded = false;
                            }
                        }
                        if (currentSummary) {
                            syncUiState = result.isSuccess()
                                    ? cleanupSucceeded
                                    ? SyncUiState.SUCCESS : SyncUiState.CLEANUP_FAILED
                                    : result.state == BleSyncResult.State.PAIRING_REQUIRED
                                    ? SyncUiState.PAIRING_REQUIRED
                                    : SyncUiState.FAILED;
                            updateSyncUi();
                        } else if (completion == null && result.isSuccess()
                                && (historyVisible || state == AppState.IDLE)) {
                            renderState();
                        }
                        if (showToast || !currentSummary && completion == null) {
                            String message = result.isSuccess()
                                    ? cleanupSucceeded
                                    ? result.message + "；手表记录已删除"
                                    : "手机已收到，但手表记录删除失败，已继续保留"
                                    : result.message;
                            showMessage(message, Toast.LENGTH_LONG);
                        }
                        if (completion != null) {
                            boolean success = result.isSuccess() && cleanupSucceeded;
                            boolean retryable = result.state
                                    == BleSyncResult.State.RETRYABLE_FAILURE
                                    || result.isSuccess() && !cleanupSucceeded;
                            completion.onFinished(success, true, retryable, success
                                    ? "已同步并删除手表记录" : result.isSuccess()
                                    ? "手机已收到，但手表记录删除失败" : result.message);
                        }
                    }
                });
    }

    private void requestBatchSync() {
        if (!canSyncNow()) return;
        if (batchSyncing) return;
        String[] missingBle = missingBlePermissions();
        if (missingBle.length > 0) {
            pendingBatchSyncAfterBlePermission = true;
            renderState();
            requestPermissions(missingBle, REQUEST_BLE_SYNC);
            return;
        }
        List<PendingSessionRepository.Record> pending = SessionStore.listPending(this);
        if (pending.isEmpty()) {
            showMessage("没有待同步记录", Toast.LENGTH_SHORT);
            return;
        }
        startPendingBatch(pending);
    }

    boolean startPhoneBatch() {
        List<PendingSessionRepository.Record> pending = SessionStore.listPending(this);
        if (pending.isEmpty()) return false;
        startPendingBatch(pending);
        return true;
    }

    private void startPendingBatch(List<PendingSessionRepository.Record> pending) {
        batchSyncQueue.clear();
        batchSyncQueue.addAll(pending);
        lastBatchFailure = "";
        batchSyncTotal = batchSyncQueue.size();
        batchSyncCompleted = 0;
        batchSyncFailed = 0;
        batchSyncAttempt = 0;
        batchSyncing = true;
        renderState();
        syncNextBatchRecord();
    }

    private void syncNextBatchRecord() {
        if (!canSyncNow()) return;
        if (!batchSyncing) return;
        if (batchSyncQueue.isEmpty()) {
            batchSyncing = false;
            batchSyncAttempt = 0;
            renderState();
            showMessage("同步完成 · " + batchSyncCompleted + " 条", Toast.LENGTH_LONG);
            return;
        }
        final ArrayList<PendingBatchSnapshot.Source> sources = new ArrayList<PendingBatchSnapshot.Source>();
        for (PendingSessionRepository.Record record : batchSyncQueue)
            sources.add(new PendingBatchSnapshot.Source(record.id, record.file));
        batchSyncAttempt = 1;
        renderState();
        // One prepared envelope and ONE GATT connection for the whole bounded group, not per file.
        BleSyncManager.get(this).syncBatch(sources, new BleSyncManager.BatchCallback() {
            @Override public void onComplete(BleSyncResult result, BleBatchProtocol.Transfer transfer) {
                if (!batchSyncing) return;
                if (!result.isSuccess() || transfer == null) {
                    stopBatchSync(result.message);
                    return;
                }
                boolean allCleaned = true;
                for (BleBatchProtocol.Entry entry : transfer.entries) {
                    boolean cleaned = false;
                    try { cleaned = SessionStore.deleteAcknowledged(MainActivity.this, entry.id, entry.jsonUtf8); }
                    catch (IOException ignored) { }
                    if (!cleaned) { allCleaned = false; continue; }
                    for (int i = batchSyncQueue.size() - 1; i >= 0; i--)
                        if (entry.id.equals(batchSyncQueue.get(i).id)) batchSyncQueue.remove(i);
                    batchSyncCompleted++;
                }
                batchSyncAttempt = 0;
                if (!allCleaned) {
                    stopBatchSync("手机已收到记录包，但部分手表文件已变化或清理失败；这些记录已保留");
                    return;
                }
                renderState();
                if (batchSyncQueue.isEmpty()) syncNextBatchRecord();
                else handler.postDelayed(new Runnable() {
                    @Override public void run() { syncNextBatchRecord(); }
                }, BatchSyncRetryPolicy.INTER_RECORD_DELAY_MS);
            }
        });
    }

    private void stopBatchSync(String message) {
        if (!BatchSyncRetryPolicy.stopBatchAfterFailure()) return;
        batchSyncing = false;
        batchSyncFailed++;
        batchSyncAttempt = 0;
        lastBatchFailure = "同步已停止：" + message + "；未确认记录已保留，请手动重试";
        renderState();
        showMessage(lastBatchFailure, Toast.LENGTH_LONG);
    }

    private void updateSyncUi() {
        if (roundLayout) {
            if (state == AppState.SUMMARY) renderRoundSummary();
            return;
        }
        if (syncStatusText == null || retrySyncButton == null) {
            return;
        }
        switch (syncUiState) {
            case SYNCING:
                syncStatusText.setText("正在同步…");
                retrySyncButton.setText("正在同步…");
                retrySyncButton.setEnabled(false);
                retrySyncButton.setAlpha(0.55f);
                break;
            case SUCCESS:
                syncStatusText.setText("已同步并清理");
                retrySyncButton.setText("已同步");
                retrySyncButton.setEnabled(false);
                retrySyncButton.setAlpha(0.55f);
                break;
            case CLEANUP_FAILED:
                syncStatusText.setText("已同步 · 清理失败");
                retrySyncButton.setText("重试清理");
                retrySyncButton.setEnabled(true);
                retrySyncButton.setAlpha(1.0f);
                break;
            case FAILED:
                syncStatusText.setText(lastSyncFailure.isEmpty() ? "未同步 · 请检查手机" : lastSyncFailure);
                retrySyncButton.setText("重试同步");
                retrySyncButton.setEnabled(true);
                retrySyncButton.setAlpha(1.0f);
                break;
            case PAIRING_REQUIRED:
                syncStatusText.setText("蓝牙认证不可用");
                retrySyncButton.setText("不可用");
                retrySyncButton.setEnabled(false);
                retrySyncButton.setAlpha(0.55f);
                break;
            case NOT_TRIED:
            default:
                syncStatusText.setText("本局尚未同步");
                retrySyncButton.setText("同步手机");
                retrySyncButton.setEnabled(
                        sessionStore != null && sessionStore.getJsonFile().isFile());
                retrySyncButton.setAlpha(retrySyncButton.isEnabled() ? 1.0f : 0.55f);
                break;
        }
    }

    private void updateRecordingValues() {
        if (roundLayout) {
            if (state == AppState.RECORDING || state == AppState.PAUSED) renderRoundRecording(false);
            return;
        }
        if (timeText == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        timeText.setText((state == AppState.PAUSED ? "暂停 " : "")
                + formatDuration(metrics.getActiveDurationMs(now)));
        if (systemTimeText != null) {
            String systemTime = WatchUiFormat.systemTime(
                    System.currentTimeMillis(), TimeZone.getDefault());
            systemTimeText.setText(systemTime);
            systemTimeText.setContentDescription("系统时间 " + systemTime);
        }
        String swingCountText = roundLayout
                ? legacyCompactCount(metrics.getSwingCount())
                : WatchUiFormat.compactCount(metrics.getSwingCount());
        swingsText.setValue(swingCountText);
        if (totalSwingText != null) totalSwingText.setText(swingCountText);
        cadenceText.setValue(roundLayout
                ? legacyCompactDecimal(metrics.getCadencePerMinute(now))
                : WatchUiFormat.compactDecimal(metrics.getCadencePerMinute(now)));
        intensityText.setValue(String.format(Locale.CHINA,
                "%.1f", metrics.getAverageIntensity()));
        speedText.setValue(roundLayout
                ? String.format(Locale.CHINA, "%.0f",
                metrics.getAverageEstimatedSpeedKmh())
                : WatchUiFormat.speed(metrics.getAverageEstimatedSpeedKmh()));
        String summaryLine = WatchUiFormat.recordingDetails(
                metrics.getMaxEstimatedSpeedKmh(),
                metrics.getRallyCount(),
                metrics.getForehandCount(),
                metrics.getBackhandCount(),
                metrics.getOtherCount());
        classText.setTextSize(summaryLine.length() > 48 ? 10 : 11);
        classText.setText(summaryLine);
        int current = metrics.getCurrentHeartRate();
        int average = metrics.getAverageHeartRate();
        heartText.setText(current > 0 ? current + " bpm" : "-- bpm");
        if (sensorStatusView != null) {
            sensorStatusView.refresh();
        }
        updateScoreButtons();
    }

    private void updateScoreButtons() {
        if (roundLayout) { renderRoundRecording(false); return; }
        if (myScoreButton != null) {
            myScoreButton.setText("我方\n" + metrics.getMyScore());
        }
        if (opponentScoreButton != null) {
            opponentScoreButton.setText("对方\n" + metrics.getOpponentScore());
        }
    }

    private Button scoreButton(final boolean mine) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setTextColor(mine ? COLOR_POSITIVE : COLOR_ACCENT);
        button.setTextSize(20);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(4), dp(3), dp(4), dp(3));
        button.setBackgroundResource(
                mine ? R.drawable.bg_score_us : R.drawable.bg_score_opponent);
        button.setContentDescription((mine ? "我方" : "对方")
                + "比分，轻点加一，长按减一");
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                incrementScore(mine);
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
        });
        button.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                decrementScore(mine);
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                return true;
            }
        });
        return button;
    }

    private MetricTileView metricTile(
            LinearLayout row, String label, String unit,
            String initialValue, boolean accentValue) {
        MetricTileView tile = new MetricTileView(label, unit, accentValue);
        tile.setValue(initialValue);
        row.addView(tile, weightedWithMargins(1.0f, 1, 0, 1, 0));
        return tile;
    }

    private LinearLayout pageIndicator(int selectedPage) {
        LinearLayout indicator = new LinearLayout(this);
        indicator.setOrientation(LinearLayout.HORIZONTAL);
        indicator.setGravity(Gravity.CENTER);
        for (int page = 0; page < 2; page++) {
            final int targetPage = page;
            TextView dot = text(page == selectedPage ? "●" : "○",
                    15, COLOR_ACCENT, Gravity.CENTER);
            dot.setTypeface(Typeface.DEFAULT_BOLD);
            dot.setClickable(true);
            dot.setFocusable(true);
            dot.setContentDescription("第 " + (page + 1) + " 页");
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (recordingPager == null || recordingPage == targetPage) return;
                    showRecordingPage(targetPage);
                    performHapticFeedback();
                }
            });
            indicator.addView(dot, new LinearLayout.LayoutParams(dp(30),
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return indicator;
    }

    private void showRecordingPage(int targetPage) {
        if (roundLayout) {
            recordingPage = targetPage == 1 ? 1 : 0;
            renderRoundRecording(false);
            applySystemBackPolicy();
            return;
        }
        if (recordingPager == null) return;
        recordingPage = targetPage == 1 ? 1 : 0;
        recordingPager.setDisplayedChild(recordingPage);
        invalidateRecordingPagerFrames();
        applySystemBackPolicy();
    }

    private void invalidateRecordingPagerFrames() {
        final RecordingPager pager = recordingPager;
        if (pager == null) return;
        // OPPO's watch compositor can present one incomplete buffer after a
        // ViewFlipper child tree is rebuilt. Dirty the same attached tree over
        // several frames so pause/resume and page changes settle completely.
        final long[] delays = new long[] {0L, 120L, 360L, 900L, 1800L};
        for (final long delay : delays) {
            pager.postDelayed(new Runnable() {
                @Override public void run() {
                    if (recordingPager != pager || !pager.isAttachedToWindow()) return;
                    invalidateViewTree(pager);
                    getWindow().getDecorView().invalidate();
                }
            }, delay);
        }
    }

    private static String legacyCompactCount(int value) {
        int safe = Math.max(0, value);
        if (safe < 1_000) return Integer.toString(safe);
        if (safe < 10_000) {
            return String.format(Locale.CHINA, "%.1fk", safe / 1_000.0);
        }
        if (safe < 1_000_000) return Math.round(safe / 1_000.0) + "k";
        return String.format(Locale.CHINA, "%.1fm", safe / 1_000_000.0);
    }

    private static String legacyCompactDecimal(double value) {
        double safe = Double.isNaN(value) || Double.isInfinite(value)
                ? 0.0 : Math.max(0.0, value);
        if (safe < 100.0) return String.format(Locale.CHINA, "%.1f", safe);
        if (safe < 1_000.0) return String.format(Locale.CHINA, "%.0f", safe);
        return legacyCompactCount(
                (int) Math.min(Integer.MAX_VALUE, Math.round(safe)));
    }

    private final class MetricTileView extends View {
        private final String metricLabel;
        private final String metricUnit;
        private final boolean accentValue;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String metricValue = "--";

        MetricTileView(String label, String unit, boolean accent) {
            super(MainActivity.this);
            metricLabel = label;
            metricUnit = unit;
            accentValue = accent;
            setBackgroundResource(R.drawable.bg_secondary);
        }

        void setValue(String value) {
            metricValue = value == null ? "--" : value;
            setContentDescription(metricLabel + " " + metricValue + " " + metricUnit);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float centerX = getWidth() / 2.0f;
            float height = getHeight();
            drawMetricText(canvas, metricLabel, 9.0f, COLOR_MUTED,
                    Typeface.DEFAULT, centerX, height * 0.22f);

            float valueSize = WatchUiFormat.metricValueTextSizeSp(metricValue);
            drawMetricText(canvas, metricValue, valueSize,
                    accentValue ? COLOR_POSITIVE : COLOR_TEXT,
                    Typeface.DEFAULT_BOLD, centerX, height * 0.57f);
            drawMetricText(canvas, metricUnit, 8.0f,
                    accentValue ? COLOR_POSITIVE : COLOR_MUTED,
                    Typeface.DEFAULT, centerX, height * 0.86f);
        }

        private void drawMetricText(Canvas canvas, String value, float sizeSp,
                int color, Typeface typeface, float centerX, float centerY) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            paint.setTypeface(typeface);
            float scaledDensity = getResources().getDisplayMetrics().scaledDensity;
            paint.setTextSize(sizeSp * scaledDensity);
            float maxWidth = Math.max(1.0f, getWidth() - dp(4));
            float measured = paint.measureText(value);
            if (!roundLayout && measured > maxWidth) {
                paint.setTextSize(Math.max(7.0f * scaledDensity,
                        paint.getTextSize() * maxWidth / measured));
            }
            paint.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics metrics = paint.getFontMetrics();
            float baseline = centerY - (metrics.ascent + metrics.descent) / 2.0f;
            canvas.drawText(value, centerX, baseline, paint);
        }
    }

    private Button actionButton(String label, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setTextSize(18);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(56));
        button.setPadding(dp(10), dp(6), dp(10), dp(6));
        button.setStateListAnimator(null);
        styleActionButton(button, label, primary);
        return button;
    }

    private void styleActionButton(Button button, String label, boolean primary) {
        button.setText(label);
        button.setBackgroundResource(
                primary ? R.drawable.bg_primary : R.drawable.bg_secondary);
        button.setTextColor(primary ? Color.rgb(12, 14, 7) : COLOR_TEXT);
    }

    private TextView text(String value, float sizeSp, int color, int gravity) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setGravity(gravity);
        view.setIncludeFontPadding(false);
        return view;
    }

    private void addWatchSummarySection(
            LinearLayout parent,
            String label,
            String value,
            float valueSizeSp,
            boolean emphasizeValue) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(8), dp(10), dp(9));
        card.setBackgroundResource(R.drawable.bg_secondary);

        TextView sectionLabel = text(label, 11, COLOR_ACCENT, Gravity.LEFT);
        sectionLabel.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(sectionLabel, fullWidthWithMargins(0, 0, 0, 4));

        TextView sectionValue = text(value, valueSizeSp, COLOR_TEXT,
                emphasizeValue ? Gravity.CENTER : Gravity.LEFT);
        sectionValue.setLineSpacing(dp(3), 1.15f);
        if (emphasizeValue) {
            sectionValue.setTypeface(Typeface.DEFAULT_BOLD);
        }
        card.addView(sectionValue, fullWidthWrap());
        parent.addView(card, fullWidthWithMargins(0, 0, 0, 7));
    }

    private LinearLayout verticalContent() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(COLOR_BACKGROUND);
        content.setPadding(dp(roundLayout ? 28 : 12), dp(roundLayout ? 18 : 10),
                dp(roundLayout ? 28 : 12), dp(roundLayout ? 18 : 10));
        return content;
    }

    private void setScrollableContent(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BACKGROUND);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
    }

    private final class RecordingPager extends ViewFlipper {
        private float downX;
        private float downY;

        RecordingPager() {
            super(MainActivity.this);
            setMeasureAllChildren(false);
            setOverScrollMode(View.OVER_SCROLL_NEVER);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
                return false;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                return Math.abs(dx) > dp(28) && Math.abs(dx) > Math.abs(dy) * 1.2f;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (Math.abs(dx) > dp(56) && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                    int target = dx < 0 ? 1 : 0;
                    if (target != recordingPage) {
                        showRecordingPage(target);
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    }
                }
                return true;
            }
            return true;
        }
    }

    private boolean isHeartRateConnected() {
        return (heartRateSensor != null || vendorHeartRateSensor != null)
                && checkSelfPermission(Manifest.permission.BODY_SENSORS)
                == PackageManager.PERMISSION_GRANTED
                && !heartRateRegistrationFailed;
    }

    private final class SensorStatusView extends View {
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path iconPath = new Path();
        private final RectF iconOval = new RectF();
        private final boolean showHeart;

        SensorStatusView(Context context) {
            this(context, true);
        }

        SensorStatusView(Context context, boolean includeHeart) {
            super(context);
            showHeart = includeHeart;
            iconPaint.setStrokeCap(Paint.Cap.ROUND);
            iconPaint.setStrokeJoin(Paint.Join.ROUND);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        void refresh() {
            setContentDescription(showHeart ? buildSensorStatus()
                    : "动作传感器：加速度" + (accelerometer == null ? "不可用" : "可用")
                    + "，陀螺仪" + (gyroscope == null ? "不可用" : "可用"));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float slot = getWidth() / (showHeart ? 3.0f : 2.0f);
            float cy = getHeight() / 2.0f;
            float size = Math.min(getHeight() * 0.36f, slot * 0.25f);
            drawLightning(canvas, slot * 0.5f, cy, size, accelerometer != null);
            drawGyroscope(canvas, slot * 1.5f, cy, size, gyroscope != null);
            if (showHeart) {
                drawHeart(canvas, slot * 2.5f, cy, size, isHeartRateConnected());
            }
        }

        private void configure(boolean connected) {
            iconPaint.setColor(connected ? COLOR_POSITIVE : COLOR_MUTED);
            iconPaint.setStyle(connected ? Paint.Style.FILL : Paint.Style.STROKE);
            iconPaint.setStrokeWidth(dp(2));
        }

        private void drawLightning(
                Canvas canvas, float cx, float cy, float size, boolean connected) {
            configure(connected);
            iconPath.reset();
            iconPath.moveTo(cx + size * 0.10f, cy - size);
            iconPath.lineTo(cx - size * 0.72f, cy + size * 0.08f);
            iconPath.lineTo(cx - size * 0.10f, cy + size * 0.08f);
            iconPath.lineTo(cx - size * 0.34f, cy + size);
            iconPath.lineTo(cx + size * 0.78f, cy - size * 0.24f);
            iconPath.lineTo(cx + size * 0.18f, cy - size * 0.24f);
            iconPath.close();
            canvas.drawPath(iconPath, iconPaint);
        }

        private void drawGyroscope(
                Canvas canvas, float cx, float cy, float size, boolean connected) {
            configure(connected);
            float radius = size * 0.92f;
            canvas.drawCircle(cx, cy, radius, iconPaint);
            Paint.Style oldStyle = iconPaint.getStyle();
            int oldColor = iconPaint.getColor();
            iconPaint.setStyle(Paint.Style.STROKE);
            iconPaint.setStrokeWidth(dp(1));
            iconPaint.setColor(connected ? COLOR_BACKGROUND : COLOR_MUTED);
            iconOval.set(cx - radius * 0.82f, cy - radius * 0.36f,
                    cx + radius * 0.82f, cy + radius * 0.36f);
            canvas.drawOval(iconOval, iconPaint);
            iconOval.set(cx - radius * 0.36f, cy - radius * 0.82f,
                    cx + radius * 0.36f, cy + radius * 0.82f);
            canvas.drawOval(iconOval, iconPaint);
            iconPaint.setStyle(oldStyle);
            iconPaint.setColor(oldColor);
        }

        private void drawHeart(
                Canvas canvas, float cx, float cy, float size, boolean connected) {
            configure(connected);
            iconPath.reset();
            iconPath.moveTo(cx, cy + size * 0.92f);
            iconPath.cubicTo(cx - size * 1.18f, cy + size * 0.20f,
                    cx - size * 1.02f, cy - size * 0.72f,
                    cx - size * 0.48f, cy - size * 0.76f);
            iconPath.cubicTo(cx - size * 0.18f, cy - size * 0.78f,
                    cx, cy - size * 0.52f, cx, cy - size * 0.30f);
            iconPath.cubicTo(cx, cy - size * 0.52f,
                    cx + size * 0.18f, cy - size * 0.78f,
                    cx + size * 0.48f, cy - size * 0.76f);
            iconPath.cubicTo(cx + size * 1.02f, cy - size * 0.72f,
                    cx + size * 1.18f, cy + size * 0.20f,
                    cx, cy + size * 0.92f);
            iconPath.close();
            canvas.drawPath(iconPath, iconPaint);
        }
    }

    private String buildSensorStatus() {
        StringBuilder status = new StringBuilder("传感器：");
        status.append(accelerometer == null ? "加速度×" : "加速度✓");
        status.append("  ");
        status.append(gyroscope == null ? "陀螺仪×" : "陀螺仪✓");
        status.append("  ");
        if (heartRateSensor == null && vendorHeartRateSensor == null) {
            status.append("心率无");
        } else if (checkSelfPermission(Manifest.permission.BODY_SENSORS)
                != PackageManager.PERMISSION_GRANTED) {
            status.append(heartRatePermissionDenied ? "心率未授权" : "心率待授权");
        } else if (heartRateRegistrationFailed) {
            status.append("心率不可用");
        } else if (latestHeartRate > 0) {
            status.append("心率✓");
        } else {
            status.append("心率等待");
        }
        if (accelerometer == null || gyroscope == null) {
            status.append("\n缺少动作传感器，仍可计时和记分");
        } else if (unreliableSensorCount > 0) {
            status.append(" · 信号弱");
        }
        if ((heartRateSensor == null && vendorHeartRateSensor == null)
                || heartRatePermissionDenied
                || heartRateRegistrationFailed) {
            status.append("\n无心率数据时，其余记录照常工作");
        }
        return status.toString();
    }

    private void scheduleWorkoutPageRestore() {
        if (!isWorkoutSessionPage()) {
            return;
        }
        handler.removeCallbacks(restoreWorkoutPageRunnable);
        // The vendor launcher can become foreground shortly after SCREEN_ON, so
        // restore after that transition instead of racing the watch face.
        handler.postDelayed(restoreWorkoutPageRunnable, 650L);
    }

    private void showSettingsDialog() {
        if (roundLayout) { showRoundSettings(); return; }
        final Dialog dialog = new Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(12));
        root.setBackgroundColor(COLOR_BACKGROUND);

        TextView title = text("设置", 22, COLOR_TEXT, Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title, fullWidthWithMargins(0, 0, 0, 16));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, 0, 0, dp(8));
        rows.addView(settingsRow("持拍手设置", rightHanded ? "右手" : "左手", new View.OnClickListener() {
            @Override public void onClick(View v) { showHandEditor(dialog); }
        }));
        rows.addView(settingsRow("系统蓝牙配对", "系统配对",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    showMessage("沿用系统蓝牙配对；无需应用内绑定", Toast.LENGTH_LONG);
                }}));
        TextView version = text("版本 v" + getAppVersionName(), 11, COLOR_MUTED, Gravity.CENTER);
        version.setPadding(0, dp(14), 0, dp(4));
        rows.addView(version, fullWidthWithMargins(0, 0, 0, 0));
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        Button close = actionButton("关闭", true);
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dialog.dismiss(); } });
        root.addView(close, fullWidthWithMargins(0, 8, 0, 0));
        dialog.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        showWatchDialog(dialog, root);
    }

    private View settingsRow(String label, String subtitle, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(24, 37, 57));
        bg.setCornerRadius(dp(18));
        row.setBackground(bg);
        row.setOnClickListener(listener);
        TextView primary = text(label, 17, COLOR_TEXT, Gravity.LEFT);
        primary.setTypeface(Typeface.DEFAULT_BOLD);
        TextView secondary = text(subtitle, 12, COLOR_MUTED, Gravity.LEFT);
        row.addView(primary, fullWidthWithMargins(0, 0, 0, 3));
        row.addView(secondary, fullWidthWithMargins(0, 0, 0, 0));
        return rowWithMargins(row, 0, 0, 0, 10, 72);
    }

    private View rowWithMargins(View view, int left, int top, int right, int bottom, int heightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(heightDp));
        lp.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        view.setLayoutParams(lp);
        return view;
    }

    private void showHandEditor(final Dialog parent) {
        final boolean[] selected = new boolean[]{rightHanded};
        final Dialog editor = new Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setGravity(Gravity.CENTER);
        root.setPadding(dp(22), dp(20), dp(22), dp(16)); root.setBackgroundColor(COLOR_BACKGROUND);
        TextView title = text("持拍手设置", 21, COLOR_TEXT, Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD); root.addView(title, fullWidthWithMargins(0, 0, 0, 18));
        final Button left = actionButton("左手", false), right = actionButton("右手", false);
        root.addView(rowWithMargins(left, 0, 0, 0, 8, 54));
        root.addView(rowWithMargins(right, 0, 0, 0, 18, 54));
        Runnable refresh = new Runnable() { @Override public void run() {
            left.setBackgroundResource(selected[0] ? R.drawable.bg_secondary : R.drawable.bg_primary);
            right.setBackgroundResource(selected[0] ? R.drawable.bg_primary : R.drawable.bg_secondary);
            left.setTextColor(selected[0] ? COLOR_TEXT : COLOR_BACKGROUND);
            right.setTextColor(selected[0] ? COLOR_BACKGROUND : COLOR_TEXT);
        }};
        left.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { selected[0] = false; refresh.run(); }});
        right.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { selected[0] = true; refresh.run(); }});
        refresh.run();
        LinearLayout actions = new LinearLayout(this); actions.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = actionButton("取消", false), save = actionButton("保存", true);
        actions.addView(cancel, weightedWithMargins(1f, 0, 0, 4, 0)); actions.addView(save, weightedWithMargins(1f, 4, 0, 0, 0));
        root.addView(actions, fullWidthWithMargins(0, 0, 0, 0));
        cancel.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { editor.dismiss(); }});
        save.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            rightHanded = selected[0]; getSharedPreferences(SETTINGS_PREFERENCES, MODE_PRIVATE).edit().putBoolean(PREF_RIGHT_HANDED, rightHanded).apply();
            editor.dismiss(); parent.dismiss(); renderState(); showSettingsDialog();
        }});
        editor.setContentView(root, new ViewGroup.LayoutParams(-1, -1)); showWatchDialog(editor, root);
    }

    private Dialog createFullScreenWatchDialog(LinearLayout panel) {
        if (!roundLayout) {
            // Preserve the square-layout AlertDialog behavior.
            return new AlertDialog.Builder(this).setView(panel).create();
        }
        Dialog dialog = new Dialog(this,
                android.R.style.Theme_Material_NoActionBar_Fullscreen);
        dialog.setContentView(panel, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return dialog;
    }

    private void showWatchDialog(Dialog dialog, LinearLayout panel) {
        dialog.show();
        Window dialogWindow = dialog.getWindow();
        if (dialogWindow == null) return;
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        WindowManager.LayoutParams params = dialogWindow.getAttributes();
        params.gravity = Gravity.CENTER;
        panel.setMinimumWidth(screenWidth);
        panel.setMinimumHeight(screenHeight);
        dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        dialogWindow.setBackgroundDrawable(new ColorDrawable(COLOR_BACKGROUND));
        dialogWindow.getDecorView().setPadding(0, 0, 0, 0);
        dialogWindow.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        params.width = screenWidth;
        params.height = screenHeight;
        dialogWindow.setAttributes(params);
        dialogWindow.setGravity(Gravity.CENTER);
        dialogWindow.setLayout(params.width, params.height);
    }

    private String roundClock() {
        return WatchUiFormat.systemTime(System.currentTimeMillis(), TimeZone.getDefault());
    }

    private void setRoundPage(RoundScreen.Scene scene) {
        if (state == AppState.COUNTDOWN) {
            scene.status = currentStatusArcs();scene.hrRing=currentHeartRateRing();
            scene.accessibilityStatus=scene.hrRing.description()+com.iamzz.picklewatch.core.WorkoutStatusArcs.legend(scene.status);
        }
        if (roundView == null || roundView.getParent() == null) {
            roundView = new RoundScreenView(this);
            roundView.setListener(new RoundScreenView.Listener() {
                @Override public void page(int page) { showRecordingPage(page); }
                @Override public void holdCancelled() {
                    showMessage("请按住至边框进度完成", Toast.LENGTH_SHORT);
                }
                @Override public void action(String id, boolean longPress) {
                    onRoundAction(id, longPress);
                }
            });
            roundView.setScene(scene);
            setContentView(roundView);
        } else roundView.setScene(scene);
    }

    private void onRoundAction(String id, boolean longPress) {
        if ("navigate_back".equals(id)) {
            if (!isWorkoutSessionPage()) onBackPressed();
            return;
        }
        if ("go".equals(id)) requestStart();
        else if ("settings".equals(id)) showSettingsDialog();
        else if ("history".equals(id)) { historyVisible = true; renderState(); }
        else if ("back".equals(id)) { historyVisible = false; renderState(); }
        else if (id.startsWith("score:")) {
            boolean mine = "score:us".equals(id);
            if (longPress) decrementScore(mine); else incrementScore(mine);
            performHapticFeedback();
        } else if ("details".equals(id)) { recordingPage = 2; renderRoundRecording(false); }
        else if ("data".equals(id)) { recordingPage = 0; renderRoundRecording(false); }
        else if ("pause".equals(id)) {
            recordingPage = 1;
            if (state == AppState.RECORDING) pauseSession();
            else if (state == AppState.PAUSED) resumeSession();
        } else if ("next".equals(id)) {
            if (state == AppState.RECORDING || state == AppState.PAUSED) {
                finishSession(SessionSavePolicy.shouldAutoSave(metrics.getMyScore(), metrics.getOpponentScore()), true);
            }
        } else if ("end".equals(id)) confirmEndSaveChoice();
        else if ("home".equals(id)) startNewSession();
        else if ("again".equals(id)) startNextGame();
        else if ("sync_all".equals(id)) requestBatchSync();
        else if (id.startsWith("record:") && historyVisible && state == AppState.IDLE && !batchSyncing) {
            String recordId = id.substring(7);
            for (PendingSessionRepository.Record r : SessionStore.listPending(this)) {
                if (r.id.equals(recordId)) {
                    if (longPress) showDeleteHistoryConfirmation(r);
                    else showRoundHistoryDetail(r);
                    break;
                }
            }
        }
    }

    private com.iamzz.picklewatch.core.WorkoutStatusArcs.Segment[] currentStatusArcs() {
        long now = SystemClock.elapsedRealtime();
        return com.iamzz.picklewatch.core.WorkoutStatusArcs.create(
            state == AppState.PAUSED ? com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase.PAUSED :
            state == AppState.COUNTDOWN ? com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase.CALIBRATING :
            com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase.RECORDING,
            accelerometer != null, gyroscope != null, isHeartRateConnected(),
            sensorsRegistered && com.iamzz.picklewatch.core.WorkoutStatusArcs.fresh(now, accelerationReceiptMs, 2000),
            sensorsRegistered && hasGyroscopeSample && com.iamzz.picklewatch.core.WorkoutStatusArcs.fresh(now, latestGyroscopeReceiptElapsedNs / 1000000L, 2000),
            sensorsRegistered && com.iamzz.picklewatch.core.WorkoutStatusArcs.fresh(now, heartReceiptMs, 10000));
    }

    private com.iamzz.picklewatch.core.HeartRateZoneRing currentHeartRateRing() {
        return com.iamzz.picklewatch.core.HeartRateZoneRing.create(latestHeartRate,
            SystemClock.elapsedRealtime(),heartReceiptMs,sensorsRegistered && isHeartRateConnected(),
            state==AppState.PAUSED?com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase.PAUSED:
            state==AppState.COUNTDOWN?com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase.CALIBRATING:
            com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase.RECORDING);
    }

    private void renderRoundRecording(boolean startTimer) {
        if (state != AppState.RECORDING && state != AppState.PAUSED) return;
        if (recordingPage == 1) setRoundPage(WatchRoundPages.controls(state == AppState.PAUSED, roundClock()));
        else {
            long now = SystemClock.elapsedRealtime();
            WatchRoundPages.Live d = new WatchRoundPages.Live();
            d.paused = state == AppState.PAUSED;
            d.clock = roundClock();
            d.battery = actualBattery;
            d.timer = formatDuration(metrics.getActiveDurationMs(now)); // Pause is named in arc metadata/details; keep timer one-screen.
            d.hrRing = currentHeartRateRing();
            d.heart = d.hrRing.heartText();
            d.acceleration = accelerometer != null;
            d.gyroscope = gyroscope != null;
            d.heartConnected = (heartRateSensor != null || vendorHeartRateSensor != null)
                    && checkSelfPermission(Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED
                    && !heartRateRegistrationFailed;
            d.status = currentStatusArcs();
            d.total = WatchUiFormat.compactCount(metrics.getSwingCount());
            d.swings = d.total;
            d.cadence = WatchUiFormat.compactDecimal(metrics.getCadencePerMinute(now));
            d.intensity = WatchUiFormat.compactDecimal(metrics.getAverageIntensity());
            d.speed = WatchUiFormat.speed(metrics.getAverageEstimatedSpeedKmh());
            // Scores retain their exact values, wrapping instead of abbreviating.
            d.scoreUs = Integer.toString(metrics.getMyScore());
            d.scoreOpponent = Integer.toString(metrics.getOpponentScore());
            d.details = "最快 " + WatchUiFormat.speed(metrics.getMaxEstimatedSpeedKmh())
                    + "km/h · 回合 " + WatchUiFormat.compactCount(metrics.getRallyCount());
            d.classes = "正 " + WatchUiFormat.compactCount(metrics.getForehandCount())
                    + "  反 " + WatchUiFormat.compactCount(metrics.getBackhandCount())
                    + "  其他 " + WatchUiFormat.compactCount(metrics.getOtherCount());
            setRoundPage(recordingPage == 2 ? WatchRoundPages.details(d) : WatchRoundPages.active(d));
        }
        if (startTimer) {
            handler.removeCallbacks(timerRunnable);
            handler.postDelayed(timerRunnable, 500L);
        }
    }

    private void renderRoundSummary() {
        long now = SystemClock.elapsedRealtime();
        String[][] stats = {
                {"比分", metrics.getMyScore() + " : " + metrics.getOpponentScore()},
                {"运动时长", formatDuration(metrics.getActiveDurationMs(now))},
                {"挥拍", WatchUiFormat.compactCount(metrics.getSwingCount()) + " 次"},
                {"节奏", WatchUiFormat.compactDecimal(metrics.getCadencePerMinute(now)) + " 次/分"},
                {"平均强度", WatchUiFormat.compactDecimal(metrics.getAverageIntensity()) + " 分"},
                {"平均球速·估算", WatchUiFormat.speed(metrics.getAverageEstimatedSpeedKmh()) + " km/h"},
                {"最快球速·估算", WatchUiFormat.speed(metrics.getMaxEstimatedSpeedKmh()) + " km/h"},
                {"最高强度", WatchUiFormat.compactDecimal(metrics.getMaxIntensity()) + " 分"},
                {"回合", WatchUiFormat.compactCount(metrics.getRallyCount()) + " 个"},
                {"最长回合", WatchUiFormat.compactCount(metrics.getLongestRallySwingCount()) + " 拍"},
                {"正手", WatchUiFormat.compactCount(metrics.getForehandCount()) + " 次"},
                {"反手", WatchUiFormat.compactCount(metrics.getBackhandCount()) + " 次"},
                {"其他", WatchUiFormat.compactCount(metrics.getOtherCount()) + " 次"},
                {"平均心率", heartValue(metrics.getAverageHeartRate()) + " bpm"},
                {"最高心率", heartValue(metrics.getMaxHeartRate()) + " bpm"},
                {"估算热量", WatchUiFormat.compactDecimal(metrics.getEstimatedCalories(now)) + " kcal"}
        };
        setRoundPage(WatchRoundPages.summary(lastSessionSaved, stats));
    }

    private void renderRoundHistory() {
        List<PendingSessionRepository.Record> records = SessionStore.listPending(this);
        ArrayList<WatchRoundPages.HistoryEntry> entries = new ArrayList<WatchRoundPages.HistoryEntry>();
        SimpleDateFormat date = new SimpleDateFormat("MM/dd  HH:mm", Locale.CHINA);
        for (PendingSessionRepository.Record r : records) {
            long time = r.startedAtMs > 0 ? r.startedAtMs : r.file.lastModified();
            long minutes = Math.max(0L, (r.activeMs + 30000L) / 60000L);
            entries.add(new WatchRoundPages.HistoryEntry(r.id, date.format(new Date(time)),
                    r.scoreUs + ":" + r.scoreOpponent,
                    "挥拍 " + r.swings + " · " + minutes + " min"
                            + (r.heartRateAverage > 0 ? " · 心率 " + r.heartRateAverage : "")));
        }
        String progress = (batchSyncCompleted + batchSyncFailed) + " / " + batchSyncTotal
                + (batchSyncAttempt > 1 ? " · 重试 " + batchSyncAttempt : "");
        String status = records.isEmpty() ? "暂无未同步记录" : batchSyncing ? "正在批量同步 " + progress
                : !lastBatchFailure.isEmpty() ? lastBatchFailure
                : records.size() + " 条待同步";
        setRoundPage(WatchRoundPages.history(entries, status,
                batchSyncing ? "正在同步 " + progress : "同步全部（" + records.size() + "）", batchSyncing));
    }

    private interface RoundDialogAction { void action(Dialog dialog, String id); }

    private Dialog showRoundDialog(final RoundScreen.Scene scene, final RoundDialogAction action) {
        final Dialog dialog = new Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        final RoundScreenView view = new RoundScreenView(this);
        view.setScene(scene);
        final Runnable safeBack = new Runnable() {
            @Override public void run() {
                String id = com.iamzz.picklewatch.core.RoundBackPolicy.action(state.name(), scene.name);
                if (id.isEmpty()) return;
                if (com.iamzz.picklewatch.core.RoundBackPolicy.SYSTEM_BACK.equals(id)) dialog.dismiss();
                else action.action(dialog, id);
            }
        };
        dialog.setCancelable(!isWorkoutSessionPage());
        dialog.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            @Override public boolean onKey(android.content.DialogInterface ignored, int code,
                    android.view.KeyEvent event) {
                if (code != android.view.KeyEvent.KEYCODE_BACK) return false;
                if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) safeBack.run();
                return true;
            }
        });
        view.setListener(new RoundScreenView.Listener() {
            @Override public void page(int page) { }
            @Override public void holdCancelled() { }
            @Override public void action(String id, boolean longPress) {
                if ("navigate_back".equals(id)) safeBack.run();
                else action.action(dialog, id);
            }
        });
        dialog.setContentView(view, new ViewGroup.LayoutParams(-1, -1));
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface ignored) {
                if (roundDialogView == view) roundDialogView = null;
            }
        });
        dialog.show();
        roundDialogView = view;
        Window window = dialog.getWindow();
        if (window != null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setBackgroundDrawable(new ColorDrawable(COLOR_BACKGROUND));
            window.getDecorView().setPadding(0, 0, 0, 0);
            window.getDecorView().setSystemUiVisibility(getWindow().getDecorView().getSystemUiVisibility());
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        return dialog;
    }

    /** Read-only pending-history detail. Sync/deletion still use their original guarded paths. */
    private void showRoundHistoryDetail(final PendingSessionRepository.Record record) {
        try {
            if (!record.file.isFile() || record.file.length()>com.iamzz.picklewatch.protocol.BleSyncProtocol.MAX_SUMMARY_BYTES) throw new IOException("记录不可读");
            java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
            java.io.FileInputStream input=new java.io.FileInputStream(record.file);
            try { byte[] chunk=new byte[4096]; int count;
                while((count=input.read(chunk))!=-1) {
                    if(bytes.size()+count>com.iamzz.picklewatch.protocol.BleSyncProtocol.MAX_SUMMARY_BYTES) throw new IOException("记录过大");
                    bytes.write(chunk,0,count);
                }
            } finally { input.close(); }
            String[][] stats=com.iamzz.picklewatch.core.WorkoutSummaryDisplay.fromJson(bytes.toString("UTF-8"));
            showRoundDialog(WatchRoundPages.historyDetail(stats,
                new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(record.startedAtMs>0?record.startedAtMs:record.file.lastModified())),batchSyncing),new RoundDialogAction() {
                @Override public void action(Dialog dialog,String id) {
                    dialog.dismiss();
                    if("sync_record".equals(id) && historyVisible && state==AppState.IDLE && !batchSyncing)
                        requestSummaryFileSync(record.file,record.id,true);
                }
            });
        } catch(IOException error) { showMessage("无法打开记录，数据已保留",Toast.LENGTH_LONG); }
    }

    private void showRoundSettings() {
        showRoundDialog(WatchRoundPages.settings(rightHanded, getAppVersionName()),
                new RoundDialogAction() {
            @Override public void action(final Dialog dialog, String id) {
                if ("close".equals(id)) dialog.dismiss();
                else if ("history".equals(id)) { dialog.dismiss(); historyVisible = true; renderState(); }
                else if ("hand".equals(id)) { dialog.dismiss(); showRoundHandEditor(); }
                else if ("system_bluetooth".equals(id)) {
                    showMessage("沿用系统蓝牙配对；无需应用内绑定", Toast.LENGTH_LONG);
                }
            }
        });
    }

    private void showRoundHandEditor() {
        final boolean[] selected = {rightHanded};
        showRoundDialog(WatchRoundPages.hand(selected[0]), new RoundDialogAction() {
            @Override public void action(Dialog dialog, String id) {
                if ("left".equals(id) || "right".equals(id)) {
                    selected[0] = "right".equals(id);
                    if (roundDialogView != null) roundDialogView.setScene(WatchRoundPages.hand(selected[0]));
                } else if ("save_hand".equals(id)) {
                    rightHanded = selected[0];
                    getSharedPreferences(SETTINGS_PREFERENCES, MODE_PRIVATE).edit()
                            .putBoolean(PREF_RIGHT_HANDED, rightHanded).apply();
                    dialog.dismiss(); renderState(); showRoundSettings();
                } else if ("cancel".equals(id)) { dialog.dismiss(); showRoundSettings(); }
            }
        });
    }

    private void showRoundEndChoice() {
        if (state != AppState.RECORDING && state != AppState.PAUSED) return;
        showRoundDialog(WatchRoundPages.end(Integer.toString(metrics.getMyScore()),
                Integer.toString(metrics.getOpponentScore()),
                !SessionSavePolicy.shouldAutoSave(metrics.getMyScore(), metrics.getOpponentScore())),
                new RoundDialogAction() {
            @Override public void action(Dialog dialog, String id) {
                dialog.dismiss();
                if ("save".equals(id)) finishAfterSaveChoice(true);
                else if ("discard".equals(id)) finishAfterSaveChoice(false);
            }
        });
    }

    private void showRoundDeleteConfirmation(final PendingSessionRepository.Record record) {
        if (record == null || !historyVisible || state != AppState.IDLE) return;
        showRoundDialog(WatchRoundPages.confirmation("history delete confirmation", "删除这条运动记录？",
                new String[]{"比分 " + record.scoreUs + ":" + record.scoreOpponent,
                        "挥拍 " + record.swings, "只删除手表本地记录", "手机中已同步的数据不受影响。"}, "删除", "delete"),
                new RoundDialogAction() {
            @Override public void action(Dialog dialog, String id) {
                dialog.dismiss();
                if (!"delete".equals(id)) return;
                String result;
                try {
                    result = SessionStore.deleteManually(MainActivity.this, record.id)
                            ? "手表记录已删除" : "记录不存在或无法删除";
                } catch (IOException error) { result = "删除失败，记录已保留"; }
                if (historyVisible && state == AppState.IDLE) renderHistory();
                showMessage(result, Toast.LENGTH_LONG);
            }
        });
    }

    private void showMessage(String message, int duration) {
        if (roundLayout && (roundDialogView != null || roundView != null)) {
            (roundDialogView != null ? roundDialogView : roundView)
                    .message(message, duration == Toast.LENGTH_LONG);
        } else Toast.makeText(this, message, duration).show();
    }

    private String getAppVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return "--";
        }
    }

    private void loadWatchSettings() {
        SharedPreferences preferences = getSharedPreferences(
                SETTINGS_PREFERENCES, MODE_PRIVATE);
        rightHanded = preferences.getBoolean(PREF_RIGHT_HANDED, true);
    }

    private void performHapticFeedback() {
        View decor = getWindow().getDecorView();
        decor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void updateKeepScreenOn() {
        if (WorkoutFlowPolicy.shouldHoldResources(state.name())) {
            // Standard Android foreground-service and wake-lock protection.
            // Vendor firmware may still override it after wrist-down/screen-off.
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                            | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
            acquireWorkoutScreenWakeLock();
            WorkoutProtectionService.start(this, state.name());
            android.util.Log.i("PickleWatchProtect",
                    "activity protection state=" + state
                            + " screenWakeLock=" + (workoutScreenWakeLock != null
                            && workoutScreenWakeLock.isHeld())
                            + " host=" + getClass().getName()
                            + " round=" + roundLayout);
        } else {
            getWindow().clearFlags(
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
            if (state == AppState.SUMMARY) {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
            } else {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
            }
            releaseWorkoutScreenWakeLock();
            if (!BleSyncManager.isTransferInProgress()) WorkoutProtectionService.stop(this);
        }
    }

    @SuppressWarnings("deprecation")
    private void acquireWorkoutScreenWakeLock() {
        // Verified X2/X3 models share the app-owned workout host and screen lock.
        // Preserve the tested X3 path; never hold this protection on Home.
        if (!(com.iamzz.picklewatch.core.WatchWorkoutHostPolicy.requiresProtectedHost(Build.MODEL) && this instanceof WorkoutActivity)) {
            return;
        }
        if (workoutScreenWakeLock == null) {
            PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
            if (powerManager == null) {
                return;
            }
            workoutScreenWakeLock = powerManager.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "PickleWatch:workout-screen");
            workoutScreenWakeLock.setReferenceCounted(false);
        }
        if (!workoutScreenWakeLock.isHeld()) {
            workoutScreenWakeLock.acquire();
        }
    }

    private void releaseWorkoutScreenWakeLock() {
        if (workoutScreenWakeLock != null && workoutScreenWakeLock.isHeld()) {
            workoutScreenWakeLock.release();
        }
    }

    @SuppressWarnings("deprecation")
    private void applyImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private LinearLayout.LayoutParams fullWidthWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams fullWidthWithMargins(
            int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = fullWidthWrap();
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private LinearLayout.LayoutParams weightedWithMargins(
            float weight, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private void addSpacer(LinearLayout parent, int heightDp) {
        View spacer = new View(this);
        parent.addView(spacer, new LinearLayout.LayoutParams(1, dp(heightDp)));
    }

    private static void invalidateViewTree(View view) {
        view.invalidate();
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int index = 0; index < group.getChildCount(); index++) {
            invalidateViewTree(group.getChildAt(index));
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static void copyVector(float[] from, float[] to) {
        if (from.length >= 3) {
            to[0] = from[0];
            to[1] = from[1];
            to[2] = from[2];
        }
    }

    private static String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    private static String heartValue(int value) {
        return value > 0 ? Integer.toString(value) : "--";
    }

    private static String safeMessage(Exception exception) {
        return exception.getMessage() == null
                ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}
