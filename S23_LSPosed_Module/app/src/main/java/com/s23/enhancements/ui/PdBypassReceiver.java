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
        if (PdBypassPolicy.ACTION_STATE_CHANGED.equals(action)) {
            // This receiver is exported, so the extra is attacker-controlled; recompute the
            // state from the live battery sticky intent instead of trusting the broadcast.
            PdBypassController.showOrCancelNotification(
                    context, PdBypassController.isDirectPowerActiveNow(context));
            PdBypassController.requestTileUpdate(context);
        }
    }
}
