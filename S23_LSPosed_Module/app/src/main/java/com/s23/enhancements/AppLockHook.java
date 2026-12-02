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
            entry.hookAllMethods(cls, "onTaskMovedToFront", chain -> {
                Object res = chain.proceed();
                String pkg = null;
                if (!chain.getArgs().isEmpty()) {
                    Object arg0 = chain.getArg(0);
                    if (arg0 instanceof ActivityManager.RunningTaskInfo) {
                        pkg = packageFromTaskInfo((ActivityManager.RunningTaskInfo) arg0);
                    }
                }
                if (pkg == null) {
                    pkg = topRunningPackage(resolveRealAppContext(sEntry));
                }
                if (pkg != null) {
                    handleForeground(pkg);
                }
                return res;
            });
            any = true;
        } catch (Throwable ignored) {
        }

        try {
            entry.hookAllMethods(cls, "onTaskCreated", chain -> {
                Object res = chain.proceed();
                if (chain.getArgs().size() >= 2 && chain.getArg(1) instanceof ComponentName) {
                    ComponentName cn = (ComponentName) chain.getArg(1);
                    handleForeground(cn.getPackageName());
                }
                return res;
            });
            any = true;
        } catch (Throwable ignored) {
        }

        try {
            entry.hookAllMethods(cls, "onTaskStackChanged", chain -> {
                Object res = chain.proceed();
                String pkg = topRunningPackage(resolveRealAppContext(sEntry));
                if (pkg != null) {
                    handleForeground(pkg);
                }
                return res;
            });
            any = true;
        } catch (Throwable ignored) {
        }
        return any;
    }

    private static boolean hookShellTaskOrganizer(HookEntry entry, Class<?> shellOrg) {
        boolean any = false;
        try {
            entry.hookAllMethods(shellOrg, "onTaskAppeared", chain -> {
                Object res = chain.proceed();
                if (!chain.getArgs().isEmpty()) {
                    Object arg0 = chain.getArg(0);
                    if (arg0 instanceof ActivityManager.RunningTaskInfo) {
                        ActivityManager.RunningTaskInfo info = (ActivityManager.RunningTaskInfo) arg0;
                        if (isForegroundTask(info)) {
                            String pkg = packageFromTaskInfo(info);
                            if (pkg != null) handleForeground(pkg);
                        }
                    }
                }
                return res;
            });
            any = true;
        } catch (Throwable ignored) {
        }

        try {
            entry.hookAllMethods(shellOrg, "onTaskInfoChanged", chain -> {
                Object res = chain.proceed();
                if (!chain.getArgs().isEmpty()) {
                    Object arg0 = chain.getArg(0);
                    if (arg0 instanceof ActivityManager.RunningTaskInfo) {
                        ActivityManager.RunningTaskInfo info = (ActivityManager.RunningTaskInfo) arg0;
                        if (isForegroundTask(info)) {
                            String pkg = packageFromTaskInfo(info);
                            if (pkg != null) handleForeground(pkg);
                        }
                    }
                }
                return res;
            });
            any = true;
        } catch (Throwable ignored) {
        }
        return any;
    }

    private static void handleForeground(String pkg) {
        HookEntry entry = sEntry;
        if (entry == null || pkg == null || pkg.isEmpty()) return;
        Context ctx = resolveRealAppContext(entry);
        if (ctx == null) return;
        ensureInitialized(ctx);

        String nonce = POLICY.onForegroundPackage(pkg, SystemClock.elapsedRealtime());
        if (nonce == null) return;

        MAIN.post(() -> launchLockScreen(ctx, pkg, nonce));
    }

    private static void launchLockScreen(Context ctx, String pkg, String nonce) {
        try {
            Log.i(TAG, "AppLock launching lock screen for " + pkg);
            Intent lockIntent = new Intent();
            lockIntent.setClassName(AppLockPolicy.SELF_PACKAGE,
                    "com.s23.enhancements.ui.AppLockActivity");
            lockIntent.putExtra(AppLockPolicy.EXTRA_TARGET_PACKAGE, pkg);
            lockIntent.putExtra(AppLockPolicy.EXTRA_NONCE, nonce);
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
            boolean observerOk = false;
            boolean receiversOk = false;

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
                        AppLockPolicy.PREF_PACKAGES
                }) {
                    ctx.getContentResolver().registerContentObserver(
                            Settings.Global.getUriFor(SettingsMirror.PREFIX + key),
                            false,
                            observer);
                }
                observerOk = true;
            } catch (Throwable t) {
                Log.w(TAG, "AppLock pref observer failed: " + t.getMessage());
            }

            try {
                BroadcastReceiver screenOffReceiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context c, Intent intent) {
                        if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                            POLICY.onScreenOff();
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
                            String pkg = intent.getStringExtra(AppLockPolicy.EXTRA_TARGET_PACKAGE);
                            String nonce = intent.getStringExtra(AppLockPolicy.EXTRA_NONCE);
                            POLICY.onUnlocked(pkg, nonce);
                        }
                    }
                };
                IntentFilter unlockFilter = new IntentFilter(AppLockPolicy.ACTION_UNLOCKED);
                if (Build.VERSION.SDK_INT >= 33) {
                    ctx.registerReceiver(unlockReceiver, unlockFilter, Context.RECEIVER_EXPORTED);
                } else {
                    ctx.registerReceiver(unlockReceiver, unlockFilter);
                }
                receiversOk = true;
            } catch (Throwable t) {
                Log.w(TAG, "AppLock receiver setup failed: " + t.getMessage());
            }

            if (configOk && observerOk && receiversOk) {
                sInitialized = true;
            } else {
                Log.w(TAG, "AppLockHook init incomplete: configOk=" + configOk
                        + ", observerOk=" + observerOk + ", receiversOk=" + receiversOk);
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
            String csv = Settings.Global.getString(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_PACKAGES);
            Set<String> locked = AppLockPolicy.parsePackages(csv);
            POLICY.updateConfig(enabled, mode, locked);
            Log.i(TAG, "AppLockHook initialized: enabled=" + enabled
                    + ", mode=" + mode + ", locked=" + locked.size());
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AppLock refreshConfig failed: " + t.getMessage());
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static String topRunningPackage(Context ctx) {
        if (ctx == null) return null;
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return null;
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty()) return null;
            return packageFromTaskInfo(tasks.get(0));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isForegroundTask(ActivityManager.RunningTaskInfo info) {
        if (info == null) return false;
        try {
            Field visibleField = info.getClass().getField("isVisible");
            Field focusedField = info.getClass().getField("isFocused");
            return Boolean.TRUE.equals(visibleField.get(info))
                    && Boolean.TRUE.equals(focusedField.get(info));
        } catch (Throwable ignored) {
            return true;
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
