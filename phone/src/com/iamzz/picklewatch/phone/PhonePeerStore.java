package com.iamzz.picklewatch.phone;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import com.iamzz.picklewatch.protocol.BlePeerTrust;

/** Android system bonding is the sole persistent trust source. Old app pins are untouched and ignored. */
final class PhonePeerStore {
    private PhonePeerStore() { }

    static synchronized boolean isAllowed(Context context, BluetoothDevice device) {
        return BlePeerTrust.isAllowed(decision(context, device));
    }

    static synchronized BlePeerTrust.Decision decision(Context context, BluetoothDevice device) {
        return BlePeerTrust.evaluate(address(device), isBonded(device));
    }

    private static boolean isBonded(BluetoothDevice device) {
        if (device == null) return false;
        try { return device.getBondState() == BluetoothDevice.BOND_BONDED; }
        catch (RuntimeException exception) { return false; }
    }

    private static String address(BluetoothDevice device) {
        if (device == null) return null;
        try { return device.getAddress(); }
        catch (RuntimeException exception) { return null; }
    }
}
