package com.s23.enhancements;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;

/**
 * SystemUI hook keeping Samsung's {@code pass_through} bypass active globally (even outside games)
 * or automatically while selected foreground apps run, and notifying the companion app when a
 * compatible PD charger enters Direct Power Mode.
 */
public final class PdBypassHook {

    private static final String TAG = "S23Enhancer";
    private static final long REASSERT_COOLDOWN_MS = 500L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile boolean sInstalled;
    private static volatile boolean sInitialized;
    private static volatile boolean sManualEnabled;
    private static volatile boolean sAutoAppForeground;
    private static volatile Set<String> sAutoApps = Collections.emptySet();
    private static int sLastPlugged;
    private static int sLastMiscEvent;
    private static long sLastReassertMs;
    private static Boolean sLastNotified;

    private PdBypassHook() {
    }

    private static boolean effectiveEnabled() {
        return PdBypassPolicy.shouldBypassBeActive(sManualEnabled, sAutoAppForeground);
    }

    public static synchronized void install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null || cl == null) return;
        sInstalled = true;

        try {
            Method appOnCreate = Application.class.getDeclaredMethod("onCreate");
            entry.hook(appOnCreate).intercept(chain -> {
                Object res = chain.proceed();
                Object receiver = chain.getThisObject();
                if (!sInitialized && receiver instanceof Context) {
                    ensureInitialized((Context) receiver);
                }
                return res;
            });
        } catch (Throwable ignored) {
        }

        Context ctx = entry.appContext();
        if (AppLockHook.isUsableAppContext(ctx)) {
            ensureInitialized(ctx);
        }
    }

    // Legacy no-flag registerReceiver() is only reached below API 33; API 33+ passes
    // RECEIVER_NOT_EXPORTED because ACTION_BATTERY_CHANGED is a protected system broadcast.
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private static void ensureInitialized(Context anyCtx) {
        if (sInitialized || !AppLockHook.isUsableAppContext(anyCtx)) return;
        synchronized (PdBypassHook.class) {
            if (sInitialized) return;
            Context ctx = anyCtx.getApplicationContext() != null
                    ? anyCtx.getApplicationContext() : anyCtx;
            if (!AppLockHook.isUsableAppContext(ctx)) return;

            boolean prefOk = false;
            boolean obsOk = false;
            boolean rxOk = false;

            try {
                ContentResolver cr = ctx.getContentResolver();
                sManualEnabled = Settings.Global.getInt(
                        cr, SettingsMirror.PREFIX + PdBypassPolicy.PREF_ENABLED, 0) != 0;
                sAutoApps = PdBypassPolicy.parseAutoApps(
                        Settings.Global.getString(cr, SettingsMirror.PREFIX + PdBypassPolicy.PREF_AUTO_APPS));
                prefOk = true;
            } catch (Throwable t) {
                Log.w(TAG, "PdBypass read pref failed: " + t.getMessage());
            }

            try {
                ContentResolver cr = ctx.getContentResolver();
                ContentObserver globalObserver = new ContentObserver(MAIN) {
                    @Override
                    public void onChange(boolean selfChange, Uri uri) {
                        onPrefChanged(ctx);
                    }
                };
                cr.registerContentObserver(
                        Settings.Global.getUriFor(SettingsMirror.PREFIX + PdBypassPolicy.PREF_ENABLED),
                        false,
                        globalObserver);
                cr.registerContentObserver(
                        Settings.Global.getUriFor(SettingsMirror.PREFIX + PdBypassPolicy.PREF_AUTO_APPS),
                        false,
                        globalObserver);

                ContentObserver systemObserver = new ContentObserver(MAIN) {
                    @Override
                    public void onChange(boolean selfChange, Uri uri) {
                        reassertIfNeeded(ctx);
                    }
                };
                cr.registerContentObserver(
                        Settings.System.getUriFor(PdBypassPolicy.SYSTEM_SETTING_PASS_THROUGH),
                        false,
                        systemObserver);
                obsOk = true;
            } catch (Throwable t) {
                Log.w(TAG, "PdBypass observer setup failed: " + t.getMessage());
            }

            try {
                BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context c, Intent intent) {
                        if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                            onBatteryChanged(ctx, intent);
                        }
                    }
                };
                IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
                Intent sticky = Build.VERSION.SDK_INT >= 33
                        ? ctx.registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                        : ctx.registerReceiver(batteryReceiver, filter);
                if (sticky != null) {
                    onBatteryChanged(ctx, sticky);
                }
                rxOk = true;
            } catch (Throwable t) {
                Log.w(TAG, "PdBypass battery receiver setup failed: " + t.getMessage());
            }

            if (effectiveEnabled()) {
                writeSystemPassThrough(ctx, true);
            }

            if (prefOk && obsOk && rxOk) {
                sInitialized = true;
                Log.i(TAG, "PdBypassHook initialized: manual=" + sManualEnabled
                        + ", autoApps=" + sAutoApps.size());
            }
        }
    }

    static void onForegroundPackage(Context ctx, String pkg) {
        if (ctx == null || pkg == null || pkg.isEmpty() || AppLockPolicy.isTransientPackage(pkg)) {
            return;
        }
        ensureInitialized(ctx);
        boolean nextAuto = sAutoApps.contains(pkg);
        if (nextAuto == sAutoAppForeground) return;
        boolean prevEffective = effectiveEnabled();
        sAutoAppForeground = nextAuto;
        boolean nextEffective = effectiveEnabled();
        if (nextEffective != prevEffective) {
            writeSystemPassThrough(ctx, nextEffective);
            dispatchNotificationState(ctx);
        }
    }

    private static void onPrefChanged(Context ctx) {
        try {
            ContentResolver cr = ctx.getContentResolver();
            sManualEnabled = Settings.Global.getInt(
                    cr, SettingsMirror.PREFIX + PdBypassPolicy.PREF_ENABLED, 0) != 0;
            sAutoApps = PdBypassPolicy.parseAutoApps(
                    Settings.Global.getString(cr, SettingsMirror.PREFIX + PdBypassPolicy.PREF_AUTO_APPS));
            if (sAutoApps.isEmpty()) {
                sAutoAppForeground = false;
            }
            boolean effective = effectiveEnabled();
            writeSystemPassThrough(ctx, effective);
            dispatchNotificationState(ctx);
        } catch (Throwable t) {
            Log.w(TAG, "PdBypass onPrefChanged failed: " + t.getMessage());
        }
    }

    private static void reassertIfNeeded(Context ctx) {
        boolean effective = effectiveEnabled();
        if (!effective) return;
        try {
            int cur = Settings.System.getInt(
                    ctx.getContentResolver(), PdBypassPolicy.SYSTEM_SETTING_PASS_THROUGH, 0);
            if (!PdBypassPolicy.shouldReassertPassThrough(effective, cur)) return;
            long now = SystemClock.elapsedRealtime();
            if (now - sLastReassertMs < REASSERT_COOLDOWN_MS) return;
            sLastReassertMs = now;
            writeSystemPassThrough(ctx, true);
        } catch (Throwable t) {
            Log.w(TAG, "PdBypass reassert failed: " + t.getMessage());
        }
    }

    private static void onBatteryChanged(Context ctx, Intent intent) {
        sLastPlugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        sLastMiscEvent = intent.getIntExtra(PdBypassPolicy.EXTRA_MISC_EVENT, 0);
        if (effectiveEnabled() && sLastPlugged != 0) {
            reassertIfNeeded(ctx);
        }
        dispatchNotificationState(ctx);
    }

    private static void dispatchNotificationState(Context ctx) {
        boolean directPower = PdBypassPolicy.isDirectPowerActive(sLastMiscEvent, sLastPlugged);
        boolean shouldNotify = PdBypassPolicy.shouldShowNotification(effectiveEnabled(), directPower);
        if (sLastNotified != null && sLastNotified == shouldNotify) {
            return;
        }
        sLastNotified = shouldNotify;
        // Authenticated path: provider call from this (system_uid) process; the provider
        // recomputes the state itself and ignores the extra, so the exported receiver
        // no longer needs to trust a broadcast.
        new Thread(() -> {
            try {
                Bundle extras = new Bundle();
                extras.putBoolean(LocalSummaryProvider.ARG_ACTIVE, shouldNotify);
                ctx.getContentResolver().call(
                        LocalSummaryProvider.URI, LocalSummaryProvider.METHOD_PD_STATE,
                        null, extras);
            } catch (Throwable t) {
                Log.w(TAG, "PdBypass provider call failed: " + t.getMessage());
            }
        }, "s23enh-pd-state").start();
    }

    private static void writeSystemPassThrough(Context ctx, boolean enabled) {
        try {
            Settings.System.putInt(
                    ctx.getContentResolver(),
                    PdBypassPolicy.SYSTEM_SETTING_PASS_THROUGH,
                    enabled ? 1 : 0);
        } catch (Throwable t) {
            Log.w(TAG, "PdBypass write pass_through=" + (enabled ? 1 : 0)
                    + " failed: " + t.getMessage());
        }
    }
}
