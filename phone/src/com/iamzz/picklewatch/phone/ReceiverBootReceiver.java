package com.iamzz.picklewatch.phone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restores the explicitly enabled BLE receiver after reboot or app update. */
public final class ReceiverBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        ReceiverService.restoreIfEnabled(context);
    }
}
