package com.s23.enhancements.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.s23.enhancements.PdBypassPolicy;

/** Protected "Turn off" action from the PD bypass notification. The manifest receiver requires
 * our signature-level permission, so only this app (whose PendingIntent carries the signature)
 * can disable the bypass. */
public final class PdBypassDisableReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        if (PdBypassPolicy.ACTION_DISABLE.equals(intent.getAction())) {
            Log.i("S23Enhancer", "PD bypass disable action accepted");
            PdBypassController.setEnabled(context, false);
        }
    }
}
