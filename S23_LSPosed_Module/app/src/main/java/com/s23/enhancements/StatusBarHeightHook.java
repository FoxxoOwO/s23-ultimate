package com.s23.enhancements;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.lang.ref.WeakReference;

/** EXPERIMENTAL: overrides the framework status_bar_height dimension inside SystemUI/system_server
 * so the status bar can be made taller/shorter without editing resources. 0/-1 means system default. */
public final class StatusBarHeightHook {

    private static final String TAG = "S23Enhancer";
    private static final int[] CANDIDATES = new int[12];
    private static final Object ID_LOCK = new Object();
    private static volatile boolean sIdsResolved;
    private static volatile int sLastLoggedPx = -1;
    private static volatile WeakReference<Object> sBarController = new WeakReference<>(null);
    private static volatile int sCachedHeightDp = Integer.MIN_VALUE;
    private static volatile boolean sObserverRegistered;

    private StatusBarHeightHook() {
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> resources = cl.loadClass("android.content.res.Resources");
            entry.hookAllMethods(resources, "getDimensionPixelSize", chain -> {
                if (!sIdsResolved) {
                    Context ctx = entry.appContext();
                    if (ctx == null) return chain.proceed();
                    synchronized (ID_LOCK) {
                        if (!sIdsResolved) {
                            String[] names = {"status_bar_height", "status_bar_height_default",
                                    "status_bar_height_portrait", "status_bar_height_landscape",
                                    "status_bar_height_compact", "sec_status_bar_height"};
                            int n = 0;
                            for (String name : names) {
                                for (String pkg : new String[]{"android", "com.android.systemui"}) {
                                    if (n >= CANDIDATES.length) break;
                                    int rid = ctx.getResources().getIdentifier(name, "dimen", pkg);
                                    if (rid != 0) CANDIDATES[n++] = rid;
                                }
                            }
                            sIdsResolved = true;
                        }
                    }
                }
                int id = (Integer) chain.getArg(0);
                boolean match = false;
                for (int candidate : CANDIDATES) {
                    if (candidate != 0 && candidate == id) {
                        match = true;
                        break;
                    }
                }
                if (!match) return chain.proceed();
                int dp = heightDp(entry);
                if (dp <= 0) return chain.proceed();
                Context ctx = entry.appContext();
                if (ctx == null) return chain.proceed();
                int px = Math.round(dp * ctx.getResources().getDisplayMetrics().density);
                if (px != sLastLoggedPx) {
                    sLastLoggedPx = px;
                    Log.i(TAG, "status_bar_height override: " + dp + "dp -> " + px + "px");
                }
                return px;
            });
            Log.i(TAG, "Hooked Resources.getDimensionPixelSize for status bar height");
        } catch (Throwable t) {
            Log.w(TAG, "Status bar height hook failed: " + t);
        }

        Context ctx = entry.appContext();
        if (ctx != null) {
            refreshCachedHeight(ctx);
            registerObserverOnce(ctx);
        }
    }

    /** SystemUI-only: override the height source and re-apply it when the preference changes. */
    public static void installLive(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> utils = cl.loadClass("com.android.internal.policy.SystemBarUtils");
            entry.hookAllMethods(utils, "getStatusBarHeight", chain -> {
                int px = heightPx(entry);
                if (px <= 0) return chain.proceed();
                logOnce(px);
                return px;
            });
            entry.hookAllMethods(utils, "getStatusBarHeightForRotation", chain -> {
                int px = heightPx(entry);
                if (px <= 0) return chain.proceed();
                logOnce(px);
                return px;
            });
            Log.i(TAG, "Hooked SystemBarUtils.getStatusBarHeight for live status bar height");
        } catch (Throwable t) {
            Log.w(TAG, "SystemBarUtils height hook failed: " + t);
        }

        try {
            Class<?> impl = cl.loadClass(
                    "com.android.systemui.statusbar.window.StatusBarWindowControllerImpl");
            entry.hookConstructors(impl, chain -> {
                Object result = chain.proceed();
                sBarController = new WeakReference<>(chain.getThisObject());
                return result;
            });
            Context ctx = entry.appContext();
            if (ctx != null) {
                refreshCachedHeight(ctx);
                registerObserverOnce(ctx);
            }
            Log.i(TAG, "Watching status bar height preference for live refresh");
        } catch (Throwable t) {
            Log.w(TAG, "Live status bar height refresh failed: " + t);
        }
    }

    private static void refreshCachedHeight(Context ctx) {
        if (ctx == null) return;
        long token = Binder.clearCallingIdentity();
        try {
            sCachedHeightDp = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PrefKeys.SB_HEIGHT_DP, -1);
        } catch (Throwable ignored) {
            sCachedHeightDp = -1;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static void registerObserverOnce(Context ctx) {
        if (ctx == null || sObserverRegistered) return;
        synchronized (StatusBarHeightHook.class) {
            if (sObserverRegistered) return;
            try {
                final Context appCtx = ctx.getApplicationContext() != null
                        ? ctx.getApplicationContext() : ctx;
                ContentObserver observer = new ContentObserver(
                        new Handler(Looper.getMainLooper())) {
                    @Override
                    public void onChange(boolean selfChange) {
                        refreshCachedHeight(appCtx);
                        applyNow();
                    }
                };
                appCtx.getContentResolver().registerContentObserver(
                        Settings.Global.getUriFor(
                                SettingsMirror.PREFIX + PrefKeys.SB_HEIGHT_DP), false, observer);
                sObserverRegistered = true;
            } catch (Throwable t) {
                Log.w(TAG, "registerObserverOnce failed: " + t);
            }
        }
    }

    private static void applyNow() {
        Object controller = sBarController.get();
        if (controller == null) return;
        try {
            Class<?> c = controller.getClass();
            java.lang.reflect.Method m = null;
            Class<?> walk = c;
            while (walk != null) {
                for (java.lang.reflect.Method candidate : walk.getDeclaredMethods()) {
                    if (candidate.getName().equals("refreshStatusBarHeight")
                            && candidate.getParameterCount() == 0) {
                        m = candidate;
                        break;
                    }
                }
                if (m != null) break;
                walk = walk.getSuperclass();
            }
            if (m != null) {
                m.setAccessible(true);
                m.invoke(controller);
                Log.i(TAG, "refreshStatusBarHeight invoked");
            }
        } catch (Throwable t) {
            Log.w(TAG, "refreshStatusBarHeight failed: " + t);
        }
    }

    private static void logOnce(int px) {
        if (px != sLastLoggedPx) {
            sLastLoggedPx = px;
            Log.i(TAG, "status bar height forced to " + px + "px");
        }
    }

    private static int heightPx(HookEntry entry) {
        int dp = heightDp(entry);
        if (dp <= 0) return 0;
        Context ctx = entry.appContext();
        if (ctx == null) return 0;
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    private static int heightDp(HookEntry entry) {
        int cached = sCachedHeightDp;
        if (cached != Integer.MIN_VALUE) return cached;
        Context ctx = entry.appContext();
        if (ctx == null) return 0;
        refreshCachedHeight(ctx);
        registerObserverOnce(ctx);
        return sCachedHeightDp == Integer.MIN_VALUE ? -1 : sCachedHeightDp;
    }
}
