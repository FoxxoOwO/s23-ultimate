package com.s23.enhancements;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Enters Android's deep Doze the moment the screen turns off and keeps the exclusion list in the
 * system power-save whitelist. Runs inside system_server (LSPosed scope "system"), so no root or
 * extra permission is needed: the process already holds DEVICE_POWER.
 */
public final class ForceDozeHook {

    private static final String TAG = "S23Enhancer";
    /** Last exclusion list written to the deviceidle whitelist (Settings.Global is readable). */
    private static final String STATE_EXCLUSIONS = "s23enh_state_doze_exclusions";

    private static volatile HookEntry sModule;
    private static volatile Object sController;
    private static volatile boolean sInstalled;
    private static volatile boolean sReceiverRegistered;
    private static volatile Field sForceIdle;
    private static volatile Method sBecomeInactive;
    private static volatile Method sExitForceIdle;
    private static volatile Method sBecomeActive;

    private ForceDozeHook() {
    }

    static synchronized void install(HookEntry module, ClassLoader cl) {
        if (sInstalled) return;
        sInstalled = true;
        sModule = module;
        // ActivityManager is not up yet when system_server starts, so the receiver is registered
        // from the DeviceIdleController constructor, which runs much later in the boot sequence.
        try {
            Class<?> clazz = cl.loadClass("com.android.server.DeviceIdleController");
            module.hookConstructors(clazz, chain -> {
                Object ready = chain.proceed();
                start(chain.getThisObject());
                return ready;
            });
            Log.i(TAG, "Force Doze hook installed");
        } catch (Throwable t) {
            Log.w(TAG, "Force Doze install failed: " + t.getMessage());
        }
    }

    private static synchronized void start(Object controller) {
        if (sReceiverRegistered) return;
        try {
            Context ctx = systemContext();
            if (ctx == null) {
                Log.w(TAG, "Force Doze: no system context");
                return;
            }
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    boolean screenOff = Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
                    // Cheap: the diff is skipped unless the stored list changed.
                    syncExclusions(c);
                    applyForce(screenOff && sModule.isPref(PrefKeys.BATTERY_FORCE_DOZE, false));
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                ctx.registerReceiver(receiver, filter);
            }
            bind(controller);
            sReceiverRegistered = true;
            Log.i(TAG, "Force Doze receiver registered");
        } catch (Throwable t) {
            Log.w(TAG, "Force Doze start failed: " + t.getMessage());
        }
    }

    private static void bind(Object controller) throws Exception {
        Field forceIdle = controller.getClass().getDeclaredField("mForceIdle");
        forceIdle.setAccessible(true);
        Method becomeInactive = controller.getClass()
                .getDeclaredMethod("becomeInactiveIfAppropriateLocked");
        becomeInactive.setAccessible(true);
        Method exitForce = null;
        try {
            exitForce = controller.getClass().getDeclaredMethod("exitForceIdleLocked");
            exitForce.setAccessible(true);
        } catch (Throwable ignored) {
        }
        Method becomeActive = null;
        try {
            becomeActive = controller.getClass().getDeclaredMethod(
                    "becomeActiveLocked", String.class, int.class);
            becomeActive.setAccessible(true);
        } catch (Throwable ignored) {
        }
        sForceIdle = forceIdle;
        sBecomeInactive = becomeInactive;
        sExitForceIdle = exitForce;
        sBecomeActive = becomeActive;
        sController = controller;
    }

    /** Toggles DeviceIdleController.mForceIdle, the same switch `cmd deviceidle force-idle` uses. */
    private static void applyForce(boolean force) {
        try {
            if (!resolveController()) return;
            synchronized (sController) {
                boolean wasForced = sForceIdle.getBoolean(sController);
                sForceIdle.setBoolean(sController, force);
                if (force) {
                    sBecomeInactive.invoke(sController);
                } else if (wasForced) {
                    if (sExitForceIdle != null) {
                        sExitForceIdle.invoke(sController);
                    }
                    if (sBecomeActive != null) {
                        sBecomeActive.invoke(sController, "screen_on", Process.myUid());
                    }
                }
            }
            Log.i(TAG, "Force Doze " + (force ? "armed" : "released"));
        } catch (Throwable t) {
            Log.w(TAG, "Force Doze apply failed: " + t.getMessage());
        }
    }

    private static boolean resolveController() throws Exception {
        if (sController != null) return true;
        // Fallback: DeviceIdleController created before our constructor hook landed.
        Object local = Class.forName("com.android.server.LocalServices")
                .getMethod("getService", Class.class)
                .invoke(null, Class.forName("com.android.server.DeviceIdleInternal"));
        if (local == null) return false;
        Field outer = local.getClass().getDeclaredField("this$0");
        outer.setAccessible(true);
        bind(outer.get(local));
        return true;
    }

    /** Mirrors the exclusion list into the deviceidle whitelist, touching only what changed. */
    private static void syncExclusions(Context ctx) {
        long token = Binder.clearCallingIdentity();
        try {
            String csv = sModule.getStringPref(PrefKeys.BATTERY_DOZE_EXCLUSIONS, "");
            String applied = Settings.Global.getString(ctx.getContentResolver(), STATE_EXCLUSIONS);
            if (applied == null) applied = "";
            if (csv.equals(applied)) return;
            Set<String> want = packages(csv);
            Set<String> had = packages(applied);
            for (String pkg : want) {
                if (!had.contains(pkg)) whitelist(pkg, true);
            }
            for (String pkg : had) {
                if (!want.contains(pkg)) whitelist(pkg, false);
            }
            Settings.Global.putString(ctx.getContentResolver(), STATE_EXCLUSIONS, csv);
        } catch (Throwable t) {
            Log.w(TAG, "Doze exclusions failed: " + t.getMessage());
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static Set<String> packages(String csv) {
        Set<String> out = new LinkedHashSet<>();
        if (csv == null) return out;
        for (String raw : csv.split(",")) {
            String pkg = raw.trim();
            if (PatchedAppRestarter.isValidPackageName(pkg)) out.add(pkg);
        }
        return out;
    }

    private static void whitelist(String pkg, boolean add) {
        try {
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class)
                    .invoke(null, "deviceidle");
            Class<?> api = Class.forName("android.os.IDeviceIdleController");
            Object service = Class.forName("android.os.IDeviceIdleController$Stub")
                    .getMethod("asInterface", IBinder.class)
                    .invoke(null, binder);
            api.getMethod(add ? "addPowerSaveWhitelistApp" : "removePowerSaveWhitelistApp",
                    String.class).invoke(service, pkg);
            Log.i(TAG, "Doze whitelist " + (add ? "+" : "-") + " " + pkg);
        } catch (Throwable t) {
            Log.w(TAG, "Doze whitelist change failed for " + pkg + ": " + t.getMessage());
        }
    }

    private static Context systemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method getSystemContext = at.getDeclaredMethod("getSystemContext");
            getSystemContext.setAccessible(true);
            return (Context) getSystemContext.invoke(at.getMethod("currentActivityThread").invoke(null));
        } catch (Throwable ignored) {
            return null;
        }
    }
}
