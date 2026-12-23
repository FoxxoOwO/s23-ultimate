package com.s23.enhancements;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.Set;

/**
 * SystemUI-side hook driving Pause Point without requiring a reboot.
 * Piggybacks on {@link AppLockHook}'s existing foreground-task listener so zero additional
 * SystemUI hooks are needed.
 */
public final class PausePointHook {

    private static final String TAG = "S23Enhancer";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final PausePointPolicy POLICY = new PausePointPolicy();

    private static volatile boolean sInitialized;
    private static volatile boolean sObserverRegistered;
    private static volatile boolean sReceiverRegistered;

    private PausePointHook() {
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private static void ensureInitialized(Context anyCtx) {
        if (sInitialized || !AppLockHook.isUsableAppContext(anyCtx)) return;
        synchronized (PausePointHook.class) {
            if (sInitialized) return;
            Context ctx = anyCtx.getApplicationContext() != null
                    ? anyCtx.getApplicationContext() : anyCtx;
            if (!AppLockHook.isUsableAppContext(ctx)) return;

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
                            PausePointPolicy.PREF_ENABLED,
                            PausePointPolicy.PREF_PACKAGES,
                            PausePointPolicy.PREF_COOLDOWN_MINUTES
                    }) {
                        ctx.getContentResolver().registerContentObserver(
                                Settings.Global.getUriFor(SettingsMirror.PREFIX + key),
                                false,
                                observer);
                    }
                    sObserverRegistered = true;
                } catch (Throwable t) {
                    Log.w(TAG, "PausePoint pref observer failed: " + t.getMessage());
                }
            }

            if (!sReceiverRegistered) {
                try {
                    BroadcastReceiver proceedReceiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context c, Intent intent) {
                            String action = intent.getAction();
                            int userId = intent.getIntExtra(PausePointPolicy.EXTRA_USER_ID, 0);
                            String pkg = intent.getStringExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE);
                            String nonce = intent.getStringExtra(PausePointPolicy.EXTRA_NONCE);
                            if (PausePointPolicy.ACTION_PROCEED.equals(action)) {
                                int grantMin = intent.getIntExtra(PausePointPolicy.EXTRA_GRANT_MINUTES, -1);
                                POLICY.onProceed(userId, pkg, nonce, grantMin, SystemClock.elapsedRealtime());
                            } else if (PausePointPolicy.ACTION_CLOSE.equals(action)) {
                                POLICY.onClose(userId, pkg, nonce);
                            }
                        }
                    };
                    IntentFilter filter = new IntentFilter();
                    filter.addAction(PausePointPolicy.ACTION_PROCEED);
                    filter.addAction(PausePointPolicy.ACTION_CLOSE);
                    if (Build.VERSION.SDK_INT >= 33) {
                        ctx.registerReceiver(proceedReceiver, filter, Context.RECEIVER_EXPORTED);
                    } else {
                        ctx.registerReceiver(proceedReceiver, filter);
                    }
                    sReceiverRegistered = true;
                } catch (Throwable t) {
                    Log.w(TAG, "PausePoint receiver setup failed: " + t.getMessage());
                }
            }

            if (configOk && sObserverRegistered && sReceiverRegistered) {
                sInitialized = true;
            }
        }
    }

    private static boolean refreshConfig(Context ctx) {
        try {
            boolean enabled = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PausePointPolicy.PREF_ENABLED, 0) != 0;
            int cooldown = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PausePointPolicy.PREF_COOLDOWN_MINUTES,
                    PausePointPolicy.DEFAULT_COOLDOWN_MINUTES);
            String csv = Settings.Global.getString(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PausePointPolicy.PREF_PACKAGES);
            Set<String> targets = AppLockPolicy.parsePackages(csv);
            POLICY.updateConfig(enabled, targets, cooldown);
            Log.i(TAG, "PausePointHook initialized: enabled=" + enabled
                    + ", cooldown=" + cooldown + ", targets=" + targets.size());
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "PausePoint refreshConfig failed: " + t.getMessage());
            return false;
        }
    }

    static void onScreenOff() {
        POLICY.onScreenOff();
    }

    static void onVisiblePackages(Context ctx, Set<String> visibleScoped) {
        if (ctx == null || visibleScoped == null || visibleScoped.isEmpty()) return;
        ensureInitialized(ctx);
        PausePointPolicy.PromptRequest req =
                POLICY.onVisiblePackages(visibleScoped, SystemClock.elapsedRealtime());
        if (req != null) {
            launchPauseScreenWithNonce(ctx, req.userId, req.packageName, req.nonce);
        }
    }

    private static void launchPauseScreenWithNonce(Context ctx, int userId, String pkg, String nonce) {
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        BixbySummaryBridge.runAsync(() -> {
            boolean ok = false;
            try {
                Bundle extras = new Bundle();
                extras.putString(LocalSummaryProvider.ARG_PACKAGE, pkg);
                extras.putString(LocalSummaryProvider.ARG_NONCE, nonce);
                extras.putInt(LocalSummaryProvider.ARG_USER_ID, userId);
                Bundle res = appCtx.getContentResolver().call(
                        LocalSummaryProvider.URI,
                        LocalSummaryProvider.METHOD_PAUSE_POINT_NONCE,
                        null,
                        extras);
                ok = res != null && res.getBoolean(LocalSummaryProvider.RES_OK, false);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to register PausePoint nonce: " + t.getMessage());
            }
            if (ok) {
                MAIN.post(() -> launchPauseScreen(appCtx, userId, pkg, nonce));
            }
        });
    }

    private static void launchPauseScreen(Context ctx, int userId, String pkg, String nonce) {
        try {
            Log.i(TAG, "PausePoint launching pause screen for " + pkg + " (user " + userId + ")");
            Intent intent = new Intent();
            intent.setClassName(AppLockPolicy.SELF_PACKAGE,
                    "com.s23.enhancements.ui.PausePointActivity");
            intent.putExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE, pkg);
            intent.putExtra(PausePointPolicy.EXTRA_ORIGIN_PACKAGE, "com.android.systemui");
            intent.putExtra(PausePointPolicy.EXTRA_NONCE, nonce);
            intent.putExtra(PausePointPolicy.EXTRA_USER_ID, userId);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            ctx.startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "PausePoint failed to launch pause screen for " + pkg + ": " + t.getMessage());
        }
    }
}
