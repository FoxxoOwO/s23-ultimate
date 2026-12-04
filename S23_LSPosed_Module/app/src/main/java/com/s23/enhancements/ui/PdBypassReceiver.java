package com.s23.enhancements.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.s23.enhancements.PdBypassPolicy;

/**
 * Handles active-bypass notifications and quick "Turn off" button taps.
 */
public final class PdBypassReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (PdBypassPolicy.ACTION_DISABLE.equals(action)) {
            PdBypassController.setEnabled(context, false);
        } else if (PdBypassPolicy.ACTION_STATE_CHANGED.equals(action)) {
            boolean active = intent.getBooleanExtra(PdBypassPolicy.EXTRA_BYPASS_ACTIVE, false);
            PdBypassController.showOrCancelNotification(
                    context, active && PdBypassController.isEnabled(context));
            PdBypassController.requestTileUpdate(context);
        }
    }
}
