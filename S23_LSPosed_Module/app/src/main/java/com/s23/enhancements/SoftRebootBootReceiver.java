package com.s23.enhancements;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.s23.enhancements.ui.MainActivity;

/**
 * Checks on {@code BOOT_COMPLETED} (which fires after both cold and soft reboots) whether any
 * Samsung/Qualcomm performance HALs survived an earlier KernelSU/module soft reboot and restarts
 * stale ones automatically when enabled.
 */
public class SoftRebootBootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        if (!context.getSharedPreferences(MainActivity.PREF_NAME, Context.MODE_PRIVATE)
                .getBoolean(PrefKeys.SYSTEM_SOFT_REBOOT_PERF_FIX, true)) {
            return;
        }
        final PendingResult pending = goAsync();
        Thread worker = new Thread(() -> {
            try {
                SoftRebootPerfFix.healIfStale();
            } finally {
                pending.finish();
            }
        }, "s23enh-boot-perf-fix");
        worker.start();
    }
}
