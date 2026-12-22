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
    private static volatile boolean sObserverRegistered;
    private static volatile boolean sReceiverRegistered;
    private static volatile boolean sManualEnabled;
    private static volatile boolean sAutoAppForeground;
    private static volatile Set<String> sAutoApps = Collections.emptySet();
    private static volatile Set<String> sLastVisiblePackages = Collections.emptySet();
    private static volatile int sLastPlugged;
    private static volatile int sLastMiscEvent;
    private static volatile long sLastReassertMs;
    private static volatile Boolean sLastNotified;
    private static final Object STATE_LOCK = new Object();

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
            if (!sObserverRegistered) {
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
                    sObserverRegistered = true;
                } catch (Throwable t) {
                    Log.w(TAG, "PdBypass observer setup failed: " + t.getMessage());
                }
            }

            if (!sReceiverRegistered) {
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
                    sReceiverRegistered = true;
                } catch (Throwable t) {
                    Log.w(TAG, "PdBypass battery receiver setup failed: " + t.getMessage());
                }
            }

            if (effectiveEnabled()) {
                writeSystemPassThrough(ctx, true);
            }

            if (prefOk && sObserverRegistered && sReceiverRegistered) {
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
        onVisiblePackages(ctx, Collections.singleton(pkg));
    }

    static void onVisiblePackages(Context ctx, Set<String> visiblePackages) {
        if (ctx == null || visiblePackages == null || visiblePackages.isEmpty()) {
            return;
        }
        ensureInitialized(ctx);
        synchronized (STATE_LOCK) {
            Set<String> cleaned = new java.util.HashSet<>();
            for (String p : visiblePackages) {
                if (p != null && !p.isEmpty() && !AppLockPolicy.isTransientPackage(p)) {
                    cleaned.add(p);
                }
            }
            if (cleaned.isEmpty()) return;
            sLastVisiblePackages = cleaned;
            boolean nextAuto = false;
            Set<String> auto = sAutoApps;
            for (String p : cleaned) {
                if (auto.contains(p)) {
                    nextAuto = true;
                    break;
                }
            }
            if (nextAuto == sAutoAppForeground) return;
            boolean prevEffective = effectiveEnabled();
            sAutoAppForeground = nextAuto;
            boolean nextEffective = effectiveEnabled();
            if (nextEffective != prevEffective) {
                writeSystemPassThrough(ctx, nextEffective);
                dispatchNotificationState(ctx);
            }
        }
    }

    private static void onPrefChanged(Context ctx) {
        try {
            ContentResolver cr = ctx.getContentResolver();
            synchronized (STATE_LOCK) {
                sManualEnabled = Settings.Global.getInt(
                        cr, SettingsMirror.PREFIX + PdBypassPolicy.PREF_ENABLED, 0) != 0;
                sAutoApps = PdBypassPolicy.parseAutoApps(
                        Settings.Global.getString(cr, SettingsMirror.PREFIX + PdBypassPolicy.PREF_AUTO_APPS));
                boolean nextAuto = false;
                for (String p : sLastVisiblePackages) {
                    if (sAutoApps.contains(p)) {
                        nextAuto = true;
                        break;
                    }
                }
                sAutoAppForeground = nextAuto;
                // Force notification state sync in case the user dismissed/toggled from notification.
                sLastNotified = null;
                boolean effective = effectiveEnabled();
                writeSystemPassThrough(ctx, effective);
                dispatchNotificationState(ctx);
            }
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
        final boolean directPower = PdBypassPolicy.isDirectPowerActive(sLastMiscEvent, sLastPlugged);
        final boolean shouldNotify = PdBypassPolicy.shouldShowNotification(effectiveEnabled(), directPower);
        if (sLastNotified != null && sLastNotified == shouldNotify) {
            return;
        }
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        BixbySummaryBridge.runAsync(() -> {
            try {
                android.os.Bundle extras = new android.os.Bundle();
                extras.putBoolean(LocalSummaryProvider.ARG_ACTIVE, shouldNotify);
                android.os.Bundle res = appCtx.getContentResolver().call(
                        LocalSummaryProvider.URI, LocalSummaryProvider.METHOD_PD_STATE,
                        null, extras);
                if (res != null && res.getBoolean(LocalSummaryProvider.RES_OK, false)) {
                    sLastNotified = shouldNotify;
                }
            } catch (Throwable t) {
                Log.w(TAG, "PdBypass provider call failed: " + t.getMessage());
            }
        });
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
