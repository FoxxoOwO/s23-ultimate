package com.s23.enhancements;

import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Prevents {@code PowerManagerService} from waking up the screen when a charger is plugged in
 * or unplugged ({@code WAKE_REASON_PLUGGED_IN = 3} / {@code android.server.power:PLUGGED:*}).
 *
 * Uses a volatile cached flag updated asynchronously via a {@link ContentObserver} so
 * {@code wakePowerGroupLocked} (which holds {@code PowerManagerService.mLock}) never performs
 * synchronous Binder IPC into {@code SettingsProvider}.
 */
public final class ChargeWakeHook {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.BATTERY_NO_WAKE_ON_CHARGE;
    static final int WAKE_REASON_PLUGGED_IN = 3;

    private static final AtomicBoolean sInstalled = new AtomicBoolean(false);
    private static final AtomicBoolean sLoggedSuppressed = new AtomicBoolean(false);
    private static volatile boolean sNoWakeOnCharge;

    private ChargeWakeHook() {
    }

    static boolean isPlugWakeCall(int reason, Object details) {
        if (reason == WAKE_REASON_PLUGGED_IN) {
            return true;
        }
        return details instanceof String
                && ((String) details).startsWith("android.server.power:PLUGGED:");
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        if (entry == null || cl == null || !sInstalled.compareAndSet(false, true)) return;
        scheduleObserverInit(entry);
        try {
            Class<?> pmsClass = cl.loadClass("com.android.server.power.PowerManagerService");
            int hooked = 0;
            for (Method m : pmsClass.getDeclaredMethods()) {
                if (!"wakePowerGroupLocked".equals(m.getName())
                        || m.getReturnType() != void.class
                        || m.getParameterCount() < 4) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if (p[2] != int.class || p[3] != String.class) {
                    continue;
                }
                entry.hook(m).intercept(chain -> {
                    Object reasonObj = chain.getArg(2);
                    Object detailsObj = chain.getArg(3);
                    if (reasonObj instanceof Integer
                            && isPlugWakeCall((Integer) reasonObj, detailsObj)
                            && sNoWakeOnCharge) {
                        if (sLoggedSuppressed.compareAndSet(false, true)) {
                            Log.i(TAG, "Suppressed screen wake on charger change: " + detailsObj);
                        }
                        return null;
                    }
                    return chain.proceed();
                });
                hooked++;
            }
            Log.i(TAG, "Hooked PowerManagerService#wakePowerGroupLocked (" + hooked + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook PowerManagerService wake-on-plug: " + t.getMessage());
        }
    }

    private static void scheduleObserverInit(HookEntry entry) {
        Handler main = new Handler(Looper.getMainLooper());
        main.postDelayed(new Runnable() {
            int tries;
            @Override
            public void run() {
                if (initObserver(entry)) return;
                if (++tries < 20) {
                    main.postDelayed(this, 2000L);
                }
            }
        }, 2000L);
    }

    private static boolean initObserver(HookEntry entry) {
        long token = Binder.clearCallingIdentity();
        try {
            Context ctx = entry.appContext();
            if (ctx == null) return false;
            Uri uri = Settings.Global.getUriFor(SettingsMirror.PREFIX + PREF);
            sNoWakeOnCharge = Settings.Global.getInt(
                    ctx.getContentResolver(), SettingsMirror.PREFIX + PREF, 0) != 0;
            ctx.getContentResolver().registerContentObserver(uri, false,
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override
                        public void onChange(boolean selfChange, Uri changedUri) {
                            long inner = Binder.clearCallingIdentity();
                            try {
                                sNoWakeOnCharge = Settings.Global.getInt(
                                        ctx.getContentResolver(), SettingsMirror.PREFIX + PREF, 0) != 0;
                            } catch (Throwable ignored) {
                            } finally {
                                Binder.restoreCallingIdentity(inner);
                            }
                        }
                    });
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }
}
