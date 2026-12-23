package com.s23.enhancements;

import android.app.ActivityManager;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

/**
 * SystemUI hook driving App Lock without requiring a device reboot.
 *
 * Watches SystemUI's {@code TaskStackChangeListeners} and {@code ShellTaskOrganizer}
 * for foreground app transitions and delegates lock/unlock state decisions to {@link AppLockPolicy}.
 */
public final class AppLockHook {

    private static final String TAG = "S23Enhancer";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AppLockPolicy POLICY = new AppLockPolicy();

    private static volatile boolean sInstalled;
    private static volatile boolean sInitialized;
    private static volatile boolean sObserverRegistered;
    private static volatile boolean sReceiversRegistered;
    private static HookEntry sEntry;

    private AppLockHook() {
    }

    static boolean isUsableAppContext(Context ctx) {
        if (ctx == null) return false;
        Context target = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        String pkg = target.getPackageName();
        return pkg != null && !pkg.isEmpty() && !"android".equals(pkg);
    }

    private static Context resolveRealAppContext(HookEntry entry) {
        if (entry == null) return null;
        Context ctx = entry.appContext();
        if (ctx != null) {
            Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
            if (isUsableAppContext(app)) return app;
        }
        return null;
    }

    public static synchronized void install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null || cl == null) return;
        sInstalled = true;
        sEntry = entry;

        boolean hooked = false;
        for (String clsName : new String[]{
                "com.android.systemui.shared.system.TaskStackChangeListeners$Impl",
                "com.android.systemui.shared.system.TaskStackChangeListeners"
        }) {
            try {
                Class<?> cls = cl.loadClass(clsName);
                hooked |= hookTaskListeners(entry, cls);
            } catch (Throwable ignored) {
            }
        }

        if (hooked) {
            Log.i(TAG, "Hooked TaskStackChangeListeners for App Lock");
        } else {
            entry.reportIssue("systemui", "AppLock TaskStackChangeListeners",
                    new ClassNotFoundException("TaskStackChangeListeners not found"));
        }

        try {
            Class<?> shellOrg = cl.loadClass("com.android.wm.shell.ShellTaskOrganizer");
            if (hookShellTaskOrganizer(entry, shellOrg)) {
                Log.i(TAG, "Hooked ShellTaskOrganizer for App Lock");
            }
        } catch (Throwable ignored) {
        }

        // Wait for Application#onCreate because onPackageReady runs before SystemUIApplication exists
        // and ActivityThread#getSystemContext() returns the "android" package (denied in app UID).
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

        Context ctx = resolveRealAppContext(entry);
        if (ctx != null) {
            ensureInitialized(ctx);
        }
    }

    private static boolean hookTaskListeners(HookEntry entry, Class<?> cls) {
        boolean any = false;
        try {
            if (entry.hookAllMethodsCount(cls, "onTaskMovedToFront", chain -> {
                Object res = chain.proceed();
                checkVisibleTasks(resolveRealAppContext(sEntry));
                return res;
            }) > 0) {
                any = true;
            }
        } catch (Throwable ignored) {
        }

        try {
            // Do not hardcode userId = 0 in onTaskCreated (breaks Work Profile / Dual Messenger):
            // query visible tasks to get the real task userId.
            if (entry.hookAllMethodsCount(cls, "onTaskCreated", chain -> {
                Object res = chain.proceed();
                checkVisibleTasks(resolveRealAppContext(sEntry));
                return res;
            }) > 0) {
                any = true;
            }
        } catch (Throwable ignored) {
        }

        try {
            if (entry.hookAllMethodsCount(cls, "onTaskStackChanged", chain -> {
                Object res = chain.proceed();
                checkVisibleTasks(resolveRealAppContext(sEntry));
                return res;
            }) > 0) {
                any = true;
            }
        } catch (Throwable ignored) {
        }
        return any;
    }

    private static boolean hookShellTaskOrganizer(HookEntry entry, Class<?> shellOrg) {
        boolean any = false;
        try {
            if (entry.hookAllMethodsCount(shellOrg, "onTaskAppeared", chain -> {
                Object res = chain.proceed();
                checkVisibleTasks(resolveRealAppContext(sEntry));
                return res;
            }) > 0) {
                any = true;
            }
        } catch (Throwable ignored) {
        }

        try {
            if (entry.hookAllMethodsCount(shellOrg, "onTaskInfoChanged", chain -> {
                Object res = chain.proceed();
                checkVisibleTasks(resolveRealAppContext(sEntry));
                return res;
            }) > 0) {
                any = true;
            }
        } catch (Throwable ignored) {
        }
        return any;
    }

    private static void launchLockScreenWithNonce(Context ctx, int userId, String pkg, String nonce) {
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        BixbySummaryBridge.runAsync(() -> {
            try {
                android.os.Bundle extras = new android.os.Bundle();
                extras.putString(LocalSummaryProvider.ARG_PACKAGE, pkg);
                extras.putString(LocalSummaryProvider.ARG_NONCE, nonce);
                extras.putInt(LocalSummaryProvider.ARG_USER_ID, userId);
                appCtx.getContentResolver().call(
                        LocalSummaryProvider.URI,
                        LocalSummaryProvider.METHOD_LOCK_APPLOCK_NONCE,
                        null,
                        extras);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to register AppLock nonce: " + t.getMessage());
            }
            MAIN.post(() -> launchLockScreen(appCtx, userId, pkg, nonce));
        });
    }

    private static void launchLockScreen(Context ctx, int userId, String pkg, String nonce) {
        try {
            Log.i(TAG, "AppLock launching lock screen for " + pkg + " (user " + userId + ")");
            Intent lockIntent = new Intent();
            lockIntent.setClassName(AppLockPolicy.SELF_PACKAGE,
                    "com.s23.enhancements.ui.AppLockActivity");
            lockIntent.putExtra(AppLockPolicy.EXTRA_TARGET_PACKAGE, pkg);
            lockIntent.putExtra(AppLockPolicy.EXTRA_NONCE, nonce);
            lockIntent.putExtra(AppLockPolicy.EXTRA_USER_ID, userId);
            lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            ctx.startActivity(lockIntent);
        } catch (Throwable t) {
            Log.w(TAG, "AppLock failed to launch lock screen for " + pkg + ": " + t.getMessage());
        }
    }

    // The legacy no-flag registerReceiver() branch is only reachable below API 33; API 33+
    // passes RECEIVER_NOT_EXPORTED for SCREEN_OFF and RECEIVER_EXPORTED for cross-process
    // APP_LOCK_UNLOCKED broadcasts from com.s23.enhancements (guarded by a single-use nonce).
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private static void ensureInitialized(Context anyCtx) {
        if (sInitialized || !isUsableAppContext(anyCtx)) return;
        synchronized (AppLockHook.class) {
            if (sInitialized) return;
            Context ctx = anyCtx.getApplicationContext() != null
                    ? anyCtx.getApplicationContext() : anyCtx;
            if (!isUsableAppContext(ctx)) return;

            boolean configOk = refreshConfig(ctx);
            if (!sObserverRegistered) {
                try {
                    ContentObserver observer = new ContentObserver(MAIN) {
                        @Override
                        public void onChange(boolean selfChange, Uri uri) {
                            refreshConfig(ctx);
                        }
                    };
                    for (String key : new String[]{
                            AppLockPolicy.PREF_ENABLED,
                            AppLockPolicy.PREF_MODE,
                            AppLockPolicy.PREF_PACKAGES,
                            AppLockPolicy.PREF_TIMEOUT_MINUTES
                    }) {
                        ctx.getContentResolver().registerContentObserver(
                                Settings.Global.getUriFor(SettingsMirror.PREFIX + key),
                                false,
                                observer);
                    }
                    sObserverRegistered = true;
                } catch (Throwable t) {
                    Log.w(TAG, "AppLock pref observer failed: " + t.getMessage());
                }
            }

            if (!sReceiversRegistered) {
                try {
                    BroadcastReceiver screenOffReceiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context c, Intent intent) {
                            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                                POLICY.onScreenOff();
                                PausePointHook.onScreenOff();
                            }
                        }
                    };
                    IntentFilter screenOffFilter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
                    if (Build.VERSION.SDK_INT >= 33) {
                        ctx.registerReceiver(screenOffReceiver, screenOffFilter, Context.RECEIVER_NOT_EXPORTED);
                    } else {
                        ctx.registerReceiver(screenOffReceiver, screenOffFilter);
                    }

                    BroadcastReceiver unlockReceiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context c, Intent intent) {
                            if (AppLockPolicy.ACTION_UNLOCKED.equals(intent.getAction())) {
                                int userId = intent.getIntExtra(AppLockPolicy.EXTRA_USER_ID, 0);
                                String pkg = intent.getStringExtra(AppLockPolicy.EXTRA_TARGET_PACKAGE);
                                String nonce = intent.getStringExtra(AppLockPolicy.EXTRA_NONCE);
                                POLICY.onUnlocked(userId, pkg, nonce, SystemClock.elapsedRealtime());
                            }
                        }
                    };
                    IntentFilter unlockFilter = new IntentFilter(AppLockPolicy.ACTION_UNLOCKED);
                    if (Build.VERSION.SDK_INT >= 33) {
                        ctx.registerReceiver(unlockReceiver, unlockFilter, Context.RECEIVER_EXPORTED);
                    } else {
                        ctx.registerReceiver(unlockReceiver, unlockFilter);
                    }
                    sReceiversRegistered = true;
                } catch (Throwable t) {
                    Log.w(TAG, "AppLock receiver setup failed: " + t.getMessage());
                }
            }

            if (configOk && sObserverRegistered && sReceiversRegistered) {
                sInitialized = true;
            } else {
                Log.w(TAG, "AppLockHook init incomplete: configOk=" + configOk
                        + ", observerOk=" + sObserverRegistered
                        + ", receiversOk=" + sReceiversRegistered);
            }
        }
    }

    private static boolean refreshConfig(Context ctx) {
        try {
            boolean enabled = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_ENABLED, 0) != 0;
            int mode = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_MODE,
                    AppLockPolicy.MODE_UNTIL_SCREEN_OFF);
            int timeoutMinutes = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_TIMEOUT_MINUTES,
                    AppLockPolicy.DEFAULT_TIMEOUT_MINUTES);
            String csv = Settings.Global.getString(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_PACKAGES);
            Set<String> locked = AppLockPolicy.parsePackages(csv);
            POLICY.updateConfig(enabled, mode, locked, timeoutMinutes);
            Log.i(TAG, "AppLockHook initialized: enabled=" + enabled
                    + ", mode=" + mode + ", timeout=" + timeoutMinutes
                    + ", locked=" + locked.size());
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AppLock refreshConfig failed: " + t.getMessage());
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static void checkVisibleTasks(Context ctx) {
        if (ctx == null) return;
        ensureInitialized(ctx);
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return;
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(4);
            if (tasks == null || tasks.isEmpty()) return;
            Set<String> visibleScoped = new java.util.LinkedHashSet<>();
            Set<String> visiblePkgs = new java.util.LinkedHashSet<>();
            for (int i = 0; i < tasks.size(); i++) {
                ActivityManager.RunningTaskInfo info = tasks.get(i);
                if (i == 0 || isVisibleTask(info)) {
                    String pkg = packageFromTaskInfo(info);
                    if (pkg != null && !pkg.isEmpty() && !AppLockPolicy.isTransientPackage(pkg)) {
                        visiblePkgs.add(pkg);
                        visibleScoped.add(AppLockPolicy.userPackageKey(userIdFromTaskInfo(info), pkg));
                    }
                }
            }
            if (visiblePkgs.isEmpty()) return;
            PdBypassHook.onVisiblePackages(ctx, visiblePkgs);
            AppLockPolicy.PromptRequest req =
                    POLICY.onVisiblePackages(visibleScoped, SystemClock.elapsedRealtime());
            if (req != null) {
                launchLockScreenWithNonce(ctx, req.userId, req.packageName, req.nonce);
            } else if (!POLICY.hasPendingPrompt()) {
                PausePointHook.onVisiblePackages(ctx, visibleScoped);
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isVisibleTask(ActivityManager.RunningTaskInfo info) {
        if (info == null) return false;
        try {
            Field visibleField = info.getClass().getField("isVisible");
            return Boolean.TRUE.equals(visibleField.get(info));
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static int userIdFromTaskInfo(ActivityManager.RunningTaskInfo info) {
        if (info == null) return 0;
        try {
            Field f = info.getClass().getField("userId");
            Object val = f.get(info);
            return val instanceof Integer ? (Integer) val : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String packageFromTaskInfo(ActivityManager.RunningTaskInfo info) {
        if (info == null) return null;
        if (info.topActivity != null) return info.topActivity.getPackageName();
        try {
            Field f = info.getClass().getField("baseActivity");
            Object val = f.get(info);
            if (val instanceof ComponentName) {
                return ((ComponentName) val).getPackageName();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
