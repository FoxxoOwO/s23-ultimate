package com.s23.enhancements;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import com.s23.enhancements.ui.MainActivity;

import java.io.File;

/**
 * Runs on {@code BOOT_COMPLETED} (both cold and soft reboots) to restart any stale performance HALs
 * from an earlier soft reboot and re-apply persistent root bind-mounts (such as Network mode unlock).
 */
public class SoftRebootBootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(MainActivity.PREF_NAME, Context.MODE_PRIVATE);
        final boolean healPerf = prefs.getBoolean(PrefKeys.SYSTEM_SOFT_REBOOT_PERF_FIX, true);
        final boolean mountCcf = prefs.getBoolean(PrefKeys.NETWORK_MODE_UNLOCK, false);
        if (!healPerf && !mountCcf) {
            return;
        }
        final PendingResult pending = goAsync();
        Thread worker = new Thread(() -> {
            try {
                if (healPerf) {
                    SoftRebootPerfFix.healIfStale();
                }
                if (mountCcf && new File(CcFeatureUnlock.PATCH_FILE).exists()) {
                    CcFeatureUnlock.ensureMounted();
                }
            } finally {
                pending.finish();
            }
        }, "s23enh-boot-tasks");
        worker.start();
    }
}
