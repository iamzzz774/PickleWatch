package com.iamzz.picklewatch;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.iamzz.picklewatch.protocol.BleTransferPolicy;
import com.iamzz.picklewatch.protocol.BleSessionEpoch;
import com.iamzz.picklewatch.protocol.BleAckGate;
import android.os.ParcelUuid;
import android.util.Log;

import com.iamzz.picklewatch.core.BleSyncResult;
import com.iamzz.picklewatch.core.PendingBatchSnapshot;
import com.iamzz.picklewatch.protocol.BleBatchProtocol;
import java.util.ArrayList;
import java.util.Collections;
import com.iamzz.picklewatch.protocol.BleSyncProtocol;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Advertises one summary over authenticated encrypted GATT and awaits a bound ACK. */
final class BleSyncManager {
    interface Callback { void onComplete(BleSyncResult result); }
    interface BatchCallback { void onComplete(BleSyncResult result, BleBatchProtocol.Transfer transfer); }

    static final String SAVED_SUCCESS = "success";
    static final String SAVED_FAILED = "failed";
    private static final String TAG = "PickleWatchBLE";
    private static final String PREFERENCES = "ble_sync";
    private static final String KEY_PREFIX = "session_";
    private final BleSessionEpoch epoch = new BleSessionEpoch();
    private final BleTransferPolicy deadlines = new BleTransferPolicy();
    private Object sessionTasks = new Object();
    private BleAckGate ackGate = new BleAckGate();
    private BluetoothGattServerCallback serverCallback;
    private AdvertiseCallback advertiseCallback;
    private static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static BleSyncManager instance;

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor executor;
    private boolean preparing;
    private Callback activeCallback;
    private String activeSessionId;
    private byte[] envelope;
    private BluetoothGattServer gattServer;
    private BluetoothLeAdvertiser advertiser;
    private BluetoothDevice phone;
    private BluetoothGattCharacteristic dataCharacteristic;
    private BluetoothGattCharacteristic ackCharacteristic;
    private List<byte[]> frames;
    private int frameIndex;
    private int maximumNotifyBytes = 20;
    private boolean advertising;
    private boolean notificationsEnabled;
    private boolean finishing;
    private boolean persistSessionResult;
    private boolean ownsSyncProtection;
    private String successMessage = "本局已通过蓝牙同步到手机";

    private void later(final long generation, Runnable task, long delay) {
        mainHandler.postAtTime(epoch.guard(generation, new Runnable() { @Override public void run() {
            if (epoch.isCurrent(generation) && activeCallback != null) task.run();
        }}), sessionTasks, SystemClock.uptimeMillis() + delay);
    }
    private void stage(String reason, long wait) {
        deadlines.stage(SystemClock.elapsedRealtime(), reason, wait);
    }
    private void watchdog(final long generation) {
        later(generation, new Runnable() { @Override public void run() {
            String reason = deadlines.expiredReason(SystemClock.elapsedRealtime());
            if (reason != null) { fail(reason); return; }
            watchdog(generation);
        }}, 250L);
    }
    private void completeIfAcknowledged() {
        if (!ackGate.takeSuccess()) return;
        finishing = true;
        later(epoch.current(), new Runnable() { @Override public void run() {
            finish(new BleSyncResult(BleSyncResult.State.SUCCESS, successMessage));
        }}, 180L);
    }

    private BleSyncManager(Context context) {
        appContext = context.getApplicationContext();
        executor = new ThreadPoolExecutor(0, 1, 15L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(2), new ThreadFactory() {
                    @Override public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable, "picklewatch-ble-sync");
                        thread.setDaemon(false);
                        return thread;
                    }
                }, new ThreadPoolExecutor.AbortPolicy());
    }

    static synchronized BleSyncManager get(Context context) {
        if (instance == null) instance = new BleSyncManager(context);
        return instance;
    }

    String getSavedState(String sessionId) {
        if (!SessionStore.isSafeSessionId(sessionId)) return SAVED_FAILED;
        return preferences().getString(KEY_PREFIX + sessionId, SAVED_FAILED);
    }

    void sync(final File summaryFile, final String sessionId, final Callback callback) {
        prepare(Collections.singletonList(new PendingBatchSnapshot.Source(sessionId, summaryFile)),
                false, new BatchCallback() {
                    @Override public void onComplete(BleSyncResult result, BleBatchProtocol.Transfer transfer) {
                        if (callback != null) callback.onComplete(result);
                    }
                });
    }

    static boolean isTransferInProgress() {
        return instance != null && (instance.preparing || instance.activeCallback != null);
    }

    void syncBatch(List<PendingBatchSnapshot.Source> sources, BatchCallback callback) {
        // Freeze file and ID references BEFORE asynchronous preparation; never re-list a live queue.
        prepare(Collections.unmodifiableList(new ArrayList<PendingBatchSnapshot.Source>(sources)), true, callback);
    }

    private void prepare(final List<PendingBatchSnapshot.Source> sources, final boolean batch,
                         final BatchCallback callback) {
        if (Looper.myLooper() != mainHandler.getLooper()) {
            mainHandler.post(new Runnable() { @Override public void run() { prepare(sources, batch, callback); }});
            return;
        }
        if (WorkoutActivity.hasActiveWorkout()) {
            callback.onComplete(new BleSyncResult(BleSyncResult.State.RETRYABLE_FAILURE,
                    "运动结束后再同步，记录已保留"), null);
            return;
        }
        if (preparing || activeCallback != null) {
            callback.onComplete(new BleSyncResult(BleSyncResult.State.IN_PROGRESS,
                    "已有蓝牙同步任务，请等待完成后手动重试"), null);
            return;
        }
        preparing = true;
        final long preparationGeneration = epoch.next();
        mainHandler.postAtTime(epoch.guard(preparationGeneration, new Runnable() {
            @Override public void run() {
                if (!preparing) return;
                preparing = false;
                epoch.next();
                mainHandler.removeCallbacksAndMessages(sessionTasks);
                sessionTasks = new Object();
                releaseTransferProtection();
                callback.onComplete(new BleSyncResult(BleSyncResult.State.RETRYABLE_FAILURE,
                        "读取打包记录超时，记录已保留，请手动重试"), null);
            }
        }), sessionTasks, SystemClock.uptimeMillis() + 8000L);
        try {
            WorkoutProtectionService.startSync(appContext);
            ownsSyncProtection = true;
            executor.execute(new Runnable() { @Override public void run() {
                try {
                    final BleBatchProtocol.Transfer transfer = batch
                            ? PendingBatchSnapshot.capture(sources)
                            : BleBatchProtocol.legacy(new BleBatchProtocol.Entry(sources.get(0).id,
                                    PendingBatchSnapshot.read(sources.get(0).file)));
                    mainHandler.post(new Runnable() { @Override public void run() {
                        if (!epoch.isCurrent(preparationGeneration)) return;
                        preparing = false;
                        mainHandler.removeCallbacksAndMessages(sessionTasks);
                        sessionTasks = new Object();
                        BleBatchProtocol.send(transfer, new BleBatchProtocol.Transport() {
                            @Override public void send(final BleBatchProtocol.Transfer selected) {
                                startPeripheral(selected.envelope, selected.id, new Callback() {
                                    @Override public void onComplete(BleSyncResult result) {
                                        if (result.isSuccess()) {
                                            SharedPreferences.Editor editor = preferences().edit();
                                            for (BleBatchProtocol.Entry entry : selected.entries)
                                                editor.putString(KEY_PREFIX + entry.id, SAVED_SUCCESS);
                                            editor.apply();
                                        }
                                        callback.onComplete(result, selected);
                                    }
                                }, false, "已通过蓝牙同步 " + selected.entries.size() + " 条原始记录");
                            }
                        });
                    }});
                } catch (final Exception exception) {
                    mainHandler.post(new Runnable() { @Override public void run() {
                        if (!epoch.isCurrent(preparationGeneration)) return;
                        preparing = false;
                        epoch.next();
                        mainHandler.removeCallbacksAndMessages(sessionTasks);
                        sessionTasks = new Object();
                        releaseTransferProtection();
                        callback.onComplete(new BleSyncResult(BleSyncResult.State.INVALID_LOCAL_SUMMARY,
                                "无法读取或打包待同步记录，记录已保留"), null);
                    }});
                }
            }});
        } catch (RuntimeException busy) {
            preparing = false;
            epoch.next();
            releaseTransferProtection();
            callback.onComplete(new BleSyncResult(BleSyncResult.State.RETRYABLE_FAILURE,
                    "无法启动蓝牙同步保护或任务，记录已保留"), null);
        }
    }

    private void startPeripheral(byte[] builtEnvelope,
                                 String sessionId, Callback callback,
                                 boolean persistResult, String completedMessage) {
        BluetoothManager manager = (BluetoothManager) appContext.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            releaseTransferProtection();
            deliver(callback, new BleSyncResult(
                    BleSyncResult.State.RETRYABLE_FAILURE, "请先开启手表蓝牙"));
            return;
        }
        advertiser = adapter.getBluetoothLeAdvertiser();
        if (advertiser == null || !adapter.isMultipleAdvertisementSupported()) {
            releaseTransferProtection();
            deliver(callback, new BleSyncResult(
                    BleSyncResult.State.RETRYABLE_FAILURE, "手表 BLE 外设模式不可用"));
            return;
        }
        activeCallback = callback;
        activeSessionId = sessionId;
        envelope = builtEnvelope;
        persistSessionResult = persistResult;
        successMessage = completedMessage;
        finishing = false;
        ackGate = new BleAckGate();
        final long generation = epoch.current();
        final BluetoothGattServer[] exactServer = new BluetoothGattServer[1];
        serverCallback = createServerCallback(generation, exactServer);
        advertiseCallback = createAdvertiseCallback(generation);
        deadlines.start(SystemClock.elapsedRealtime(), "未找到手机接收端，记录已保留，请手动重试", BleTransferPolicy.DISCOVERY_MS);
        watchdog(generation);
        try {
            gattServer = manager.openGattServer(appContext, serverCallback);
            exactServer[0] = gattServer;
        } catch (SecurityException exception) {
            gattServer = null;
        }
        if (gattServer == null) {
            finish(new BleSyncResult(BleSyncResult.State.RETRYABLE_FAILURE,
                    "无法打开手表蓝牙发送服务"));
            return;
        }
        BluetoothGattService service = new BluetoothGattService(
                UUID.fromString(BleSyncProtocol.SERVICE_UUID),
                BluetoothGattService.SERVICE_TYPE_PRIMARY);
        dataCharacteristic = new BluetoothGattCharacteristic(
                UUID.fromString(BleSyncProtocol.WRITE_UUID),
                BluetoothGattCharacteristic.PROPERTY_INDICATE,
                BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED);
        dataCharacteristic.addDescriptor(new BluetoothGattDescriptor(
                CCCD_UUID,
                BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED
                        | BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED));
        ackCharacteristic = new BluetoothGattCharacteristic(
                UUID.fromString(BleSyncProtocol.ACK_UUID),
                BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED);
        service.addCharacteristic(dataCharacteristic);
        service.addCharacteristic(ackCharacteristic);
        try {
            if (!gattServer.addService(service)) {
                finish(new BleSyncResult(BleSyncResult.State.RETRYABLE_FAILURE,
                        "无法注册手表蓝牙发送服务"));
                return;
            }
        } catch (SecurityException exception) {
            finish(new BleSyncResult(BleSyncResult.State.RETRYABLE_FAILURE,
                    "缺少蓝牙服务权限"));
            return;
        }

    }

    private BluetoothGattServerCallback createServerCallback(final long generation, final BluetoothGattServer[] exactServer) {
        return new BluetoothGattServerCallback() {
        @Override public void onServiceAdded(final int status, final BluetoothGattService service) {
            mainHandler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, exactServer[0], gattServer) || activeCallback == null) return;
            Log.i(TAG, "GATT service added status=" + status);
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("手表蓝牙发送服务注册失败");
                return;
            }
            startAdvertising();
            }});
        }

        @Override public void onConnectionStateChange(final BluetoothDevice device, final int status, final int newState) {
            mainHandler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, exactServer[0], gattServer) || activeCallback == null) return;
            Log.i(TAG, "phone connection status=" + status + " state=" + newState);
            if (activeCallback == null) return;
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                if (!WatchPeerStore.isAllowed(appContext, device)) {
                    rejectConnection(device, "需系统蓝牙配对，记录已保留");
                    return;
                }
                if (phone != null) {
                    if (!phone.equals(device)) rejectConnection(device, "已有手机正在同步");
                    return;
                }
                phone = device;
                deadlines.connected(SystemClock.elapsedRealtime());
                stage("等待手机订阅超时，记录已保留", BleTransferPolicy.SERVICE_MS + BleTransferPolicy.MTU_MS + BleTransferPolicy.SUBSCRIBE_MS);
                stopAdvertising();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED && !finishing
                    && phone != null && phone.equals(device)) {
                fail("手机蓝牙连接已断开");
            }
            }});
        }

        @Override public void onMtuChanged(final BluetoothDevice device, final int mtu) {
            mainHandler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, exactServer[0], gattServer) || activeCallback == null) return;
            if (!isActiveAllowedPeer(device)) return;
            if (!BleTransferPolicy.ackMtuReady(mtu, true)) { fail(BleTransferPolicy.MTU_REASON); return; }
            maximumNotifyBytes = Math.min(512, mtu - 3);
            Log.i(TAG, "phone MTU=" + mtu + " notifyBytes=" + maximumNotifyBytes);
            }});
        }

        @Override public void onDescriptorWriteRequest(final BluetoothDevice device, final int requestId,
                final BluetoothGattDescriptor descriptor, final boolean preparedWrite, final boolean responseNeeded,
                final int offset, final byte[] value) {
            final byte[] copiedValue = value == null ? null : value.clone();
            mainHandler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, exactServer[0], gattServer) || activeCallback == null) return;
            boolean valid = !preparedWrite && offset == 0 && descriptor != null
                    && CCCD_UUID.equals(descriptor.getUuid())
                    && descriptor.getCharacteristic() == dataCharacteristic
                    && isActiveAllowedPeer(device) && maximumNotifyBytes >= 32
                    && !notificationsEnabled
                    && Arrays.equals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE, copiedValue);
            if (valid) valid = WatchPeerStore.isAllowed(appContext, device);
            sendResponse(device, requestId, responseNeeded,
                    valid ? BluetoothGatt.GATT_SUCCESS : BluetoothGatt.GATT_FAILURE);
            if (valid) {
                phone = device;
                notificationsEnabled = true;
                frames = BleSyncProtocol.frames(envelope, maximumNotifyBytes);
                frameIndex = 0;
                Log.i(TAG, "phone subscribed frames=" + frames.size());
                stage("数据帧确认超时，记录已保留", BleTransferPolicy.RECEIVE_IDLE_MS);
                sendNextFrame();
            }
            }});
        }

        @Override public void onNotificationSent(final BluetoothDevice device, final int status) {
            mainHandler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, exactServer[0], gattServer) || activeCallback == null) return;
            if (activeCallback == null || !notificationsEnabled
                    || !isActiveAllowedPeer(device)) return;
            if (status != BluetoothGatt.GATT_SUCCESS) {
                ackGate.finalConfirmed(false);
                fail("手机未确认蓝牙数据帧，记录已保留");
                return;
            }
            deadlines.progress(SystemClock.elapsedRealtime());
            if (frames != null && frameIndex == frames.size() - 1) ackGate.finalConfirmed(true);
            frameIndex++;
            if (frames != null && frameIndex < frames.size()) sendNextFrame();
            else {
                stage("等待手机保存确认超时，记录已保留", BleTransferPolicy.STORE_ACK_MS);
                completeIfAcknowledged();
            }
            }});
        }

        @Override public void onCharacteristicWriteRequest(final BluetoothDevice device, final int requestId,
                final BluetoothGattCharacteristic characteristic, final boolean preparedWrite,
                final boolean responseNeeded, final int offset, final byte[] value) {
            final byte[] copiedValue = value == null ? null : value.clone();
            mainHandler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, exactServer[0], gattServer) || activeCallback == null) return;
            boolean valid = characteristic == ackCharacteristic && !preparedWrite && offset == 0
                    && isActiveAllowedPeer(device)
                    && WatchPeerStore.isAllowed(appContext, device)
                    && ackGate.accept(activeSessionId, envelope, copiedValue);
            sendResponse(device, requestId, responseNeeded,
                    valid ? BluetoothGatt.GATT_SUCCESS : BluetoothGatt.GATT_FAILURE);
            if (valid) completeIfAcknowledged();
            }});
        }
    };
    }

    private void startAdvertising() {
        if (activeCallback == null || advertiser == null || advertising) return;
        AdvertiseSettings settings = new AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setConnectable(true).setTimeout(0)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build();
        AdvertiseData data = new AdvertiseData.Builder().setIncludeDeviceName(false)
                .addManufacturerData(BleSyncProtocol.DISCOVERY_MANUFACTURER_ID,
                        BleSyncProtocol.watchDiscoveryMarker()).build();
        AdvertiseData response = new AdvertiseData.Builder().setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid.fromString(BleSyncProtocol.SERVICE_UUID)).build();
        try { advertiser.startAdvertising(settings, data, response, advertiseCallback); }
        catch (SecurityException exception) { fail("缺少蓝牙广播权限"); }
    }

    private AdvertiseCallback createAdvertiseCallback(final long generation) { return new AdvertiseCallback() {
        @Override public void onStartSuccess(final AdvertiseSettings settingsInEffect) {
            mainHandler.post(new Runnable() { @Override public void run() {
                if (!epoch.isCurrent(generation) || activeCallback == null) return;
            advertising = true;
            Log.i(TAG, "watch advertisement ready");
            }});
        }
        @Override public void onStartFailure(final int errorCode) {
            mainHandler.post(new Runnable() { @Override public void run() {
                if (!epoch.isCurrent(generation) || activeCallback == null) return;
            fail("手表蓝牙广播失败（" + errorCode + "）");
            }});
        }
    };
    }

    private void sendNextFrame() {
        if (activeCallback == null || gattServer == null || phone == null || frames == null
                || frameIndex >= frames.size() || !isActiveAllowedPeer(phone)) return;
        dataCharacteristic.setValue(frames.get(frameIndex));
        try {
            boolean accepted = gattServer.notifyCharacteristicChanged(phone, dataCharacteristic, true);
            if (frameIndex == frames.size() - 1) ackGate.finalSubmitted(accepted);
            if (!accepted) {
                fail("无法发送蓝牙数据帧");
            }
        } catch (SecurityException exception) { fail("缺少蓝牙连接权限"); }
    }

    private void sendResponse(BluetoothDevice device, int requestId, boolean needed, int status) {
        if (!needed || gattServer == null) return;
        try { gattServer.sendResponse(device, requestId, status, 0, null); }
        catch (RuntimeException ignored) { }
    }

    private boolean isActiveAllowedPeer(BluetoothDevice device) {
        if (device == null || phone == null || !phone.equals(device)
                || !WatchPeerStore.isAllowed(appContext, device)) return false;
        try {
            return com.iamzz.picklewatch.protocol.BlePeerTrust.isActivePeer(
                    phone.getAddress(), device.getAddress(), true);
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private void rejectConnection(BluetoothDevice device, String reason) {
        Log.w(TAG, reason);
        if (gattServer != null && device != null) {
            try { gattServer.cancelConnection(device); }
            catch (RuntimeException ignored) { }
        }
    }

    private void fail(final String message) {
        finish(new BleSyncResult(BleSyncResult.State.RETRYABLE_FAILURE, message));
    }

    private void finish(BleSyncResult result) {
        Callback callback = activeCallback;
        String sessionId = activeSessionId;
        if (callback == null) return;
        activeCallback = null;
        activeSessionId = null;
        epoch.next();
        mainHandler.removeCallbacksAndMessages(sessionTasks);
        sessionTasks = new Object();
        Log.i(TAG, "sync finish state=" + result.state + " message=" + result.message);
        stopAdvertising();
        if (gattServer != null) {
            if (phone != null) {
                try { gattServer.cancelConnection(phone); } catch (RuntimeException ignored) { }
            }
            try { gattServer.clearServices(); } catch (RuntimeException ignored) { }
            try { gattServer.close(); } catch (RuntimeException ignored) { }
        }
        gattServer = null;
        advertiser = null;
        phone = null;
        dataCharacteristic = null;
        ackCharacteristic = null;
        frames = null;
        frameIndex = 0;
        envelope = null;
        maximumNotifyBytes = 20;
        notificationsEnabled = false;
        advertising = false;
        finishing = false;
        if (persistSessionResult) {
            preferences().edit().putString(KEY_PREFIX + sessionId,
                    result.isSuccess() ? SAVED_SUCCESS : SAVED_FAILED).apply();
        }
        persistSessionResult = false;
        successMessage = "本局已通过蓝牙同步到手机";
        releaseTransferProtection();
        callback.onComplete(result);
    }

    private void releaseTransferProtection() {
        if (ownsSyncProtection) WorkoutProtectionService.stopSyncSoon(appContext);
        ownsSyncProtection = false;
    }

    private void stopAdvertising() {
        if (advertiser != null && advertiseCallback != null) {
            try { advertiser.stopAdvertising(advertiseCallback); } catch (RuntimeException ignored) { }
        }
        advertising = false;
    }

    private void deliver(final Callback callback, final BleSyncResult result) {
        if (callback == null) return;
        mainHandler.post(new Runnable() { @Override public void run() { callback.onComplete(result); } });
    }

    private SharedPreferences preferences() {
        return appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

}
