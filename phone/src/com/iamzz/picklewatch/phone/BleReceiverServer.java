package com.iamzz.picklewatch.phone;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.iamzz.picklewatch.protocol.BleSessionEpoch;
import com.iamzz.picklewatch.protocol.BleTransferPolicy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import android.util.Log;

import com.iamzz.picklewatch.phone.core.SessionRepository;
import com.iamzz.picklewatch.phone.core.BleStoredTransfer;
import com.iamzz.picklewatch.protocol.BleSyncProtocol;
import com.iamzz.picklewatch.protocol.BlePeerTrust;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** Phone-side BLE central: scans for a pending watch summary, receives notifications, stores, then ACKs. */
final class BleReceiverServer {
    private static final String TAG = "PickleWatchReceiver";
    private static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private final BleSessionEpoch epoch = new BleSessionEpoch();
    private final BleTransferPolicy deadlines = new BleTransferPolicy();
    private Object sessionTasks = new Object();
    private final ExecutorService storage = new ThreadPoolExecutor(0, 1, 15L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(2), new ThreadPoolExecutor.AbortPolicy());
    private boolean discoveryStarted;
    private boolean servicesHandled;
    private boolean ackWritePending;
    private boolean pullConnection, requestPending, ackConfirmed;
    private final com.iamzz.picklewatch.phone.core.PhonePull.Window pull = new com.iamzz.picklewatch.phone.core.PhonePull.Window();
    private final Runnable pullTimeout = new Runnable() {
        @Override public void run() {
            if (running && pull.expire(SystemClock.elapsedRealtime()))
                status("未发现手表，请打开手表匹克球首页后再下拉");
        }
    };

    boolean syncing() {
        return running && !ackConfirmed && (pull.active(SystemClock.elapsedRealtime()) || connecting || gatt != null);
    }

    void requestPull() {
        if (!running || gatt != null || connecting || !pull.open(SystemClock.elapsedRealtime())) return;
        if (!scanning) startScanning();
        if (!running) return;
        lastFailure = "";
        status("正在查找手表 · 请保持手表匹克球首页亮屏");
        handler.removeCallbacks(pullTimeout);
        handler.postDelayed(pullTimeout, BleTransferPolicy.DISCOVERY_MS);
    }
    private int failures;
    private int negotiatedMtu = 23;
    private boolean mtuPending, storing, connecting;
    private String lastFailure = "";
    private String lastResult = "等待手表发送记录";
    private void status(String stage) {
        if (listener != null) listener.onStatus(stage, lastFailure);
    }
    private void stage(String reason, long wait) {
        deadlines.stage(SystemClock.elapsedRealtime(), reason, wait);
        status(reason.replace("超时", ""));
    }
    private void later(final long generation, Runnable task, long delay) {
        handler.postAtTime(epoch.guard(generation, new Runnable() { @Override public void run() {
            if (running && epoch.isCurrent(generation)) task.run();
        }}), sessionTasks, SystemClock.uptimeMillis() + delay);
    }
    private void watchdog(final long generation) {
        later(generation, new Runnable() { @Override public void run() {
            String reason = deadlines.expiredReason(SystemClock.elapsedRealtime());
            if (reason != null) { reconnectLater(reason); return; }
            watchdog(generation);
        }}, 250L);
    }

    interface Listener {
        void onReady();
        void onSessionStored();
        void onFatal(String message);
        void onStatus(String stage, String lastFailure);
    }

    private final Context context;
    private final SessionRepository repository;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BleSyncProtocol.FrameCollector collector = new BleSyncProtocol.FrameCollector();
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic dataCharacteristic;
    private BluetoothGattCharacteristic ackCharacteristic;
    private boolean running;
    private boolean scanning;
    private boolean notificationsEnabled;
    private boolean notificationSubscriptionPending;

    BleReceiverServer(Context context, SessionRepository repository, Listener listener) {
        this.context = context.getApplicationContext();
        this.repository = repository;
        this.listener = listener;
    }

    synchronized void start() throws IOException {
        if (Looper.myLooper() != handler.getLooper()) throw new IllegalStateException("BLE lifecycle requires main Handler");
        if (running) return;
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) throw new IOException("此手机不支持蓝牙");
        if (!adapter.isEnabled()) throw new IOException("请先开启手机蓝牙");
        try { scanner = adapter.getBluetoothLeScanner(); }
        catch (SecurityException exception) { scanner = null; }
        if (scanner == null) throw new IOException("无法启动 BLE 扫描");
        running = true;
        startScanning();
    }

    synchronized void stop() {
        if (Looper.myLooper() != handler.getLooper()) throw new IllegalStateException("BLE lifecycle requires main Handler");
        running = false;
        storage.shutdown();
        handler.removeCallbacksAndMessages(null);
        stopScanning();
        closeGatt();
        scanner = null;
        adapter = null;
        collector.reset();
    }

    private synchronized void startScanning() {
        if (!running || scanner == null || scanning || gatt != null || connecting) return;
        ScanFilter sessionMarker = new ScanFilter.Builder()
                .setManufacturerData(BleSyncProtocol.DISCOVERY_MANUFACTURER_ID,
                        BleSyncProtocol.watchDiscoveryMarker()).build();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        try {
            ScanFilter available = new ScanFilter.Builder()
                    .setManufacturerData(BleSyncProtocol.DISCOVERY_MANUFACTURER_ID, BleSyncProtocol.pullMarker()).build();
            scanner.startScan(java.util.Arrays.asList(sessionMarker, available), settings, scanCallback);
            scanning = true;
            Log.i(TAG, "scanning for watch summaries");
            if (listener != null) listener.onReady();
            status(lastResult);
        } catch (SecurityException exception) {
            fatal("缺少附近设备权限");
        } catch (RuntimeException exception) {
            fatal("BLE 扫描启动失败");
        }
    }

    private synchronized void stopScanning() {
        if (scanner != null && scanning) {
            try { scanner.stopScan(scanCallback); } catch (RuntimeException ignored) { }
        }
        scanning = false;
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            handler.post(new Runnable() { @Override public void run() { if (result != null && scanning) considerResult(result); }});
        }
        @Override public void onBatchScanResults(List<ScanResult> results) {
            handler.post(new Runnable() { @Override public void run() {
                if (results == null || !scanning) return;
                for (ScanResult result : results) {
                    if (result != null && considerResult(result)) return;
                }
            }});
        }
        @Override public void onScanFailed(int errorCode) {
            handler.post(new Runnable() { @Override public void run() { if(running && scanning) fatal("BLE 扫描失败（" + errorCode + "）"); }});
        }
    };

    private synchronized boolean considerResult(ScanResult result) {
        if (result.getScanRecord() == null) return false;
        byte[] marker = result.getScanRecord().getManufacturerSpecificData(
                BleSyncProtocol.DISCOVERY_MANUFACTURER_ID);
        boolean requested = java.util.Arrays.equals(marker, BleSyncProtocol.pullMarker());
        if (requested ? !pull.active(SystemClock.elapsedRealtime()) : !BleSyncProtocol.isSessionDiscoveryMarker(marker)) return false;
        if (!considerPeer(result.getDevice(), result.getRssi())) return false;
        pullConnection = requested;
        pull.close();
        handler.removeCallbacks(pullTimeout);
        status("正在连接手表…");
        return true;
    }

    private synchronized boolean considerPeer(
            final BluetoothDevice device, int rssi) {
        if (!running || gatt != null || connecting) return false;
        BlePeerTrust.Decision decision = PhonePeerStore.decision(context, device);
        if (!BlePeerTrust.isAllowed(decision)) {
            if (decision == BlePeerTrust.Decision.REJECT_UNBONDED) {
                lastFailure = "需系统蓝牙配对，记录已保留";
                status("需系统蓝牙配对；配对后自动发现");
            }
            Log.w(TAG, "ignored watch advertisement: " + decision);
            return false;
        }
        stopScanning();
        final long generation = epoch.next();
        deadlines.start(SystemClock.elapsedRealtime(), "连接手表超时，记录已保留", BleTransferPolicy.CONNECT_MS);
        watchdog(generation);
        connectBonded(device, rssi);
        return true;
    }

    private synchronized void connectBonded(final BluetoothDevice device, int rssi) {
        if (!running || gatt != null || connecting) return;
        if (!PhonePeerStore.isAllowed(context, device)) {
            reconnectLater("配对状态无效，请确认系统配对；记录已保留"); return;
        }
        Log.i(TAG, "bonded watch summary found rssi=" + rssi + "; connecting");
        connecting = true;
        final long generation = epoch.current();
        stage("连接手表超时，记录已保留", BleTransferPolicy.CONNECT_MS);
        later(generation, new Runnable() {
            @Override public void run() {
                synchronized (BleReceiverServer.this) {
                    if (!running || gatt != null || !epoch.isCurrent(generation)) return;
                    if (!PhonePeerStore.isAllowed(context, device)) { reconnectLater("配对状态无效，记录已保留"); return; }
                    try {
                        gatt = device.connectGatt(context, false, createGattCallback(generation), BluetoothDevice.TRANSPORT_LE);
                    } catch (SecurityException exception) {
                        fatal("缺少蓝牙连接权限");
                        return;
                    } catch (RuntimeException exception) {
                        reconnectLater("connectGatt failed");
                        return;
                    }
                    connecting = false;
                    if (gatt == null) reconnectLater("无法创建蓝牙连接，记录已保留");
                }
            }
        }, 350L);
    }

    private BluetoothGattCallback createGattCallback(final long generation) { return new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(final BluetoothGatt callbackGatt, final int status, final int newState) {
            handler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, callbackGatt, gatt) || !running) return;
            if (callbackGatt != gatt || !running) return;
            Log.i(TAG, "watch connection status=" + status + " state=" + newState);
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                if (!isGattPeerAllowed()) {
                    reconnectLater("需系统蓝牙配对，记录已保留");
                    return;
                }
                if (discoveryStarted) return;
                discoveryStarted = true;
                deadlines.connected(SystemClock.elapsedRealtime());
                stage("发现手表服务超时，记录已保留", BleTransferPolicy.SERVICE_MS);
                try {
                    if (!callbackGatt.discoverServices()) reconnectLater("service discovery rejected");
                } catch (SecurityException exception) { fatal("缺少蓝牙连接权限"); }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (ackConfirmed) { reconnectLater("transfer complete"); return; }
                reconnectLater("watch disconnected status=" + status);
            }
            }});
        }

        @Override public void onServicesDiscovered(final BluetoothGatt callbackGatt, final int status) {
            handler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, callbackGatt, gatt) || !running) return;
            if (callbackGatt != gatt || !running || !isGattPeerAllowed()) return;
            if (servicesHandled || !discoveryStarted) return;
            servicesHandled = true;
            Log.i(TAG, "watch services discovered status=" + status);
            if (status != BluetoothGatt.GATT_SUCCESS) { reconnectLater("service discovery failed"); return; }
            BluetoothGattService service = callbackGatt.getService(UUID.fromString(BleSyncProtocol.SERVICE_UUID));
            dataCharacteristic = service == null ? null
                    : service.getCharacteristic(UUID.fromString(BleSyncProtocol.WRITE_UUID));
            ackCharacteristic = service == null ? null
                    : service.getCharacteristic(UUID.fromString(BleSyncProtocol.ACK_UUID));
            // GATT characteristic permission bits are local-server metadata and are not
            // reliably exposed to a remote Android client (Android 16 reports zero here).
            // Transport security is enforced by bonding, encrypted server permissions,
            // and the pinned-peer checks before every transfer operation.
            if (dataCharacteristic == null || ackCharacteristic == null) {
                // Android caches a bonded peripheral's GATT table by address. PickleWatch's
                // service gained the settings characteristic in a later release, so phones
                // that had discovered an older table can reconnect forever while seeing the
                // stale schema. Refresh only after a successful discovery proves that one of
                // our required characteristics is absent, then reconnect and rediscover.
                boolean refreshed = refreshGattCache(callbackGatt);
                Log.w(TAG, "incompatible cached watch service; cacheRefresh=" + refreshed
                        + " data=" + (dataCharacteristic != null)
                        + " ack=" + (ackCharacteristic != null));
                reconnectLater("incompatible watch service; cache refresh=" + refreshed);
                return;
            }
            continueSessionTransfer();
            }});
        }

        @Override public void onMtuChanged(final BluetoothGatt callbackGatt, final int mtu, final int status) {
            handler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, callbackGatt, gatt) || !running) return;
            if (callbackGatt != gatt || !running || !isGattPeerAllowed()) return;
            if (!mtuPending) return;
            mtuPending = false;
            if (!BleTransferPolicy.ackMtuReady(mtu, status == BluetoothGatt.GATT_SUCCESS)) {
                reconnectLater(BleTransferPolicy.MTU_REASON); return;
            }
            negotiatedMtu = mtu;
            if (!pullConnection) { enableNotifications(); return; }
            requestPending = true;
            stage("请求手表同步超时", BleTransferPolicy.SUBSCRIBE_MS);
            ackCharacteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            ackCharacteristic.setValue(BleSyncProtocol.pullMarker());
            try {
                if (!callbackGatt.writeCharacteristic(ackCharacteristic)) reconnectLater("手表同步请求未发出");
            } catch (RuntimeException e) { reconnectLater("手表同步请求失败"); }
            }});
        }

        @Override public void onDescriptorWrite(final BluetoothGatt callbackGatt,
                final BluetoothGattDescriptor descriptor, final int status) {
            handler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, callbackGatt, gatt) || !running) return;
            if (callbackGatt != gatt || !running || !isGattPeerAllowed()) return;
            if (!notificationSubscriptionPending || descriptor == null
                    || descriptor != dataCharacteristic.getDescriptor(CCCD_UUID)) return;
            notificationSubscriptionPending = false;
            Log.i(TAG, "notification descriptor status=" + status);
            if (status != BluetoothGatt.GATT_SUCCESS) {
                reconnectLater("notification subscription failed");
            } else {
                if (!PhonePeerStore.isAllowed(context, callbackGatt.getDevice())) {
                    reconnectLater("系统蓝牙配对状态失效，记录已保留");
                    return;
                }
                notificationsEnabled = true;
                if (!storing) stage("接收数据无进展超时，记录已保留", BleTransferPolicy.RECEIVE_IDLE_MS);
            }
            }});
        }

        @Override public void onCharacteristicChanged(final BluetoothGatt callbackGatt,
                final BluetoothGattCharacteristic characteristic) {
            final byte[] bytes = characteristic.getValue();
            final byte[] receivedValue = bytes == null ? null : bytes.clone();
            handler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, callbackGatt, gatt) || !running) return;
            if (callbackGatt != gatt || !running || characteristic != dataCharacteristic
                    || !isGattPeerAllowed()) return;
            if (storing) return;
            deadlines.progress(SystemClock.elapsedRealtime());
            byte[] value = receivedValue;
            if (pullConnection && java.util.Arrays.equals(value, BleSyncProtocol.emptyReply())) {
                lastResult = "手表没有待同步记录";
                reconnectLater("transfer complete");
                return;
            }
            pullConnection = false;
            BleSyncProtocol.FrameState state = collector.accept(value);
            if (state == BleSyncProtocol.FrameState.ERROR) {
                reconnectLater("malformed watch frame");
            } else if (state == BleSyncProtocol.FrameState.COMPLETE) {
                handleEnvelope(collector.takeCompletedEnvelope());
            }
            }});
        }

        @Override public void onCharacteristicWrite(final BluetoothGatt callbackGatt,
                final BluetoothGattCharacteristic characteristic, final int status) {
            handler.post(new Runnable() { @Override public void run() {
                if (!epoch.matches(generation, callbackGatt, gatt) || !running) return;
            if (callbackGatt != gatt || !isGattPeerAllowed()) return;
            if (characteristic == ackCharacteristic && requestPending) {
                requestPending = false;
                if (status == BluetoothGatt.GATT_SUCCESS) enableNotifications();
                else reconnectLater("手表暂时无法同步");
                return;
            }
            if (characteristic != ackCharacteristic || !ackWritePending) return;
            ackWritePending = false;
            Log.i(TAG, "durable-store ACK write status=" + status);
            if (status != BluetoothGatt.GATT_SUCCESS) {
                reconnectLater("ACK rejected by watch");
                return;
            }
            failures = 0;
            ackConfirmed = true;
            lastResult = "记录已保存并确认";
            status(lastResult);
            later(generation, new Runnable() {
                @Override public void run() { reconnectLater("transfer complete"); }
            }, 350L);
            }});
        }
    };
    }

    private synchronized void continueSessionTransfer() {
        if (!running || gatt == null) return;
        if (dataCharacteristic == null || ackCharacteristic == null) {
            reconnectLater("incompatible watch service");
            return;
        }
        try {
            mtuPending = true;
            stage(BleTransferPolicy.MTU_REASON, BleTransferPolicy.MTU_MS);
            status("正在协商蓝牙数据通道（需要 MTU ≥ 35）");
            // No speculative CCCD operation while requestMtu remains unresolved.
            if (!gatt.requestMtu(247)) { mtuPending = false; reconnectLater(BleTransferPolicy.MTU_REASON); }
        } catch (SecurityException exception) { fatal("缺少蓝牙连接权限"); }
    }

    private synchronized void enableNotifications() {
        if (!running || gatt == null || dataCharacteristic == null
                || notificationsEnabled || notificationSubscriptionPending) return;
        if (!BleTransferPolicy.ackMtuReady(negotiatedMtu, !mtuPending)) {
            reconnectLater(BleTransferPolicy.MTU_REASON); return;
        }
        stage("订阅手表数据超时，记录已保留", BleTransferPolicy.SUBSCRIBE_MS);
        BluetoothGattDescriptor cccd = dataCharacteristic.getDescriptor(CCCD_UUID);
        if (cccd == null) { reconnectLater("watch notification descriptor missing"); return; }
        // Descriptor permissions are enforced by the watch GATT server but are
        // not part of the remote attribute metadata reliably exposed by Android.
        try {
            if (!gatt.setCharacteristicNotification(dataCharacteristic, true)) {
                reconnectLater("notification enable rejected"); return;
            }
            cccd.setValue(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE);
            collector.reset();
            notificationSubscriptionPending = true;
            if (!gatt.writeDescriptor(cccd)) {
                notificationSubscriptionPending = false;
                reconnectLater("descriptor write rejected");
            }
        } catch (SecurityException exception) { fatal("缺少蓝牙连接权限"); }
    }

    private void handleEnvelope(final byte[] envelope) {
        if (storing || !isGattPeerAllowed()) return;
        storing = true;
        stage("手机保存及确认超时，手表记录已保留", BleTransferPolicy.STORE_ACK_MS);
        final long generation = epoch.current();
        final BluetoothGatt exactGatt = gatt;
        try {
            storage.execute(new Runnable() { @Override public void run() {
                String failure = null;
                BleStoredTransfer.Result result = null;
                try { result = BleStoredTransfer.store(repository, envelope, System.currentTimeMillis(),
                        new BleStoredTransfer.Saved() { public void accept(String id) { HealthExport.saved(context, id); } }); }
                catch (IOException exception) { failure = exception.getMessage(); }
                catch (RuntimeException exception) { failure = "手机未能保存记录包，手表记录已保留"; }
                final String resultFailure = failure;
                final BleStoredTransfer.Result stored = result;
                handler.post(new Runnable() { @Override public void run() {
                    if (!running || !epoch.isCurrent(generation) || gatt != exactGatt) return;
                    if (resultFailure != null || stored == null) {
                        reconnectLater(resultFailure == null ? "记录包未能持久保存，手表记录已保留" : resultFailure); return;
                    }
                    if (!isGattPeerAllowed() || !PhonePeerStore.isAllowed(context, exactGatt.getDevice())) {
                        reconnectLater("配对状态已改变，记录已保留"); return;
                    }
                    if (listener != null) listener.onSessionStored(); // includes idempotent retry after stale completion
                    status("已持久保存 " + stored.recordCount + " 条原始记录，正在确认");
                    writeAck(stored.transferId, envelope);
                }});
            }});
        } catch (RuntimeException busy) { reconnectLater("手机保存任务繁忙，手表记录已保留"); }
    }


    private void writeAck(String sessionId, byte[] envelope) {
        if (!isGattPeerAllowed() || ackCharacteristic == null) {
            reconnectLater("ACK channel unavailable");
            return;
        }
        if (!BleTransferPolicy.ackMtuReady(negotiatedMtu, !mtuPending)) {
            reconnectLater(BleTransferPolicy.MTU_REASON); return;
        }
        stage("手机保存确认写入超时，手表记录已保留", BleTransferPolicy.STORE_ACK_MS);
        byte[] ack = BleSyncProtocol.buildAck(sessionId, envelope);
        ackCharacteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        ackCharacteristic.setValue(ack);
        ackWritePending = true;
        try {
            if (!gatt.writeCharacteristic(ackCharacteristic)) reconnectLater("ACK write rejected");
        } catch (SecurityException exception) { fatal("缺少蓝牙连接权限"); }
    }

    private boolean refreshGattCache(BluetoothGatt target) {
        if (target == null) return false;
        try {
            java.lang.reflect.Method refresh = target.getClass().getMethod("refresh");
            Object result = refresh.invoke(target);
            return result instanceof Boolean && (Boolean) result;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            Log.w(TAG, "unable to refresh Android GATT cache", exception);
            return false;
        }
    }

    private synchronized void reconnectLater(String reason) {
        if (!running) return;
        boolean success = "transfer complete".equals(reason);
        if (success) { failures = 0; lastFailure = ""; }
        else { failures = Math.min(10, failures + 1); lastFailure = reason; }
        if (!success) lastResult = "等待手表发送记录";
        closeGatt();
        collector.reset();
        final long generation = epoch.current();
        long delay = BleTransferPolicy.rescanDelay(failures);
        status(success ? lastResult : "同步暂停，" + delay / 1000 + "秒后恢复接收；可在手表手动重试");
        later(generation, new Runnable() { @Override public void run() { startScanning(); }}, delay);
    }

    private synchronized void closeGatt() {
        epoch.next();
        handler.removeCallbacksAndMessages(sessionTasks);
        sessionTasks = new Object();
        pullConnection = requestPending = ackConfirmed = false;
        connecting = false;
        discoveryStarted = false;
        servicesHandled = false;
        ackWritePending = false;
        negotiatedMtu = 23;
        mtuPending = false;
        storing = false;
        BluetoothGatt closing = gatt;
        gatt = null;
        dataCharacteristic = null;
        ackCharacteristic = null;
        notificationsEnabled = false;
        notificationSubscriptionPending = false;
        if (closing != null) {
            try { closing.disconnect(); } catch (RuntimeException ignored) { }
            try { closing.close(); } catch (RuntimeException ignored) { }
        }
    }

    private boolean isGattPeerAllowed() {
        BluetoothGatt current = gatt;
        return current != null && PhonePeerStore.isAllowed(context, current.getDevice());
    }

    private void fatal(String message) {
        stop();
        if (listener != null) listener.onFatal(message);
    }
}