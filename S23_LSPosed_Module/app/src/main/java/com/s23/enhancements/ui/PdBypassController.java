package com.s23.enhancements.ui;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.util.Log;

import com.s23.enhancements.PdBypassPolicy;
import com.s23.enhancements.R;
import com.s23.enhancements.SettingsMirror;

/**
 * Companion-app controller for PD Charging Bypass state, QS tile synchronization,
 * and active-bypass notification management.
 */
public final class PdBypassController {

    private static final String TAG = "S23Enhancer";
    private static final String CHANNEL_ID = "pd_bypass_active";
    private static final int NOTIFICATION_ID = 4101;

    private PdBypassController() {
    }

    public static boolean isEnabled(Context ctx) {
        if (ctx == null) return false;
        return ctx.getSharedPreferences(MainActivity.PREF_NAME, Context.MODE_PRIVATE)
                .getBoolean(PdBypassPolicy.PREF_ENABLED, false);
    }

    public static boolean isPassThroughActive(Context ctx) {
        if (ctx == null) return false;
        if (isEnabled(ctx)) return true;
        try {
            return Settings.System.getInt(
                    ctx.getContentResolver(), PdBypassPolicy.SYSTEM_SETTING_PASS_THROUGH, 0) == 1;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean setEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return false;
        boolean sysOk = true;
        try {
            sysOk = Settings.System.putInt(
                    ctx.getContentResolver(),
                    PdBypassPolicy.SYSTEM_SETTING_PASS_THROUGH,
                    enabled ? 1 : 0);
        } catch (Throwable t) {
            Log.w(TAG, "PdBypass System write failed: " + t.getMessage());
            sysOk = false;
        }
        ctx.getSharedPreferences(MainActivity.PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PdBypassPolicy.PREF_ENABLED, enabled)
                .apply();
        SettingsMirror.putBoolean(ctx, PdBypassPolicy.PREF_ENABLED, enabled);
        requestTileUpdate(ctx);
        showOrCancelNotification(ctx, isPassThroughActive(ctx) && isDirectPowerActiveNow(ctx));
        return sysOk;
    }

    public static boolean isDirectPowerActiveNow(Context ctx) {
        if (ctx == null) return false;
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent sticky = Build.VERSION.SDK_INT >= 33
                    ? ctx.registerReceiver(null, filter, Context.RECEIVER_NOT_EXPORTED)
                    : ctx.registerReceiver(null, filter);
            if (sticky == null) return false;
            int plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            int misc = sticky.getIntExtra(PdBypassPolicy.EXTRA_MISC_EVENT, 0);
            return PdBypassPolicy.isDirectPowerActive(misc, plugged);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void showOrCancelNotification(Context ctx, boolean active) {
        if (ctx == null) return;
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm == null) return;

        if (!active || !isPassThroughActive(ctx)) {
            nm.cancel(NOTIFICATION_ID);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                ctx.getString(R.string.notif_pd_bypass_channel),
                NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(channel);

        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.putExtra(MainActivity.EXTRA_FOLDER, MainActivity.FOLDER_BATTERY);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                ctx, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent disableIntent = new Intent(ctx, PdBypassDisableReceiver.class);
        disableIntent.setAction(PdBypassPolicy.ACTION_DISABLE);
        PendingIntent disablePi = PendingIntent.getBroadcast(
                ctx, 1, disableIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notif = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_pd_bypass)
                .setContentTitle(ctx.getString(R.string.notif_pd_bypass_title))
                .setContentText(ctx.getString(R.string.notif_pd_bypass_text))
                .setStyle(new Notification.BigTextStyle()
                        .bigText(ctx.getString(R.string.notif_pd_bypass_text)))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(contentPi)
                .addAction(new Notification.Action.Builder(
                        null,
                        ctx.getString(R.string.notif_pd_bypass_turn_off),
                        disablePi).build())
                .build();

        nm.notify(NOTIFICATION_ID, notif);
    }

    public static void requestTileUpdate(Context ctx) {
        if (ctx == null) return;
        try {
            TileService.requestListeningState(
                    ctx, new ComponentName(ctx, PdBypassTileService.class));
        } catch (Throwable ignored) {
        }
    }
}
