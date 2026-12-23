package com.s23.enhancements;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Browser-side hook driving Pause Point for distracting websites (e.g. YouTube, Reddit, Instagram,
 * X, TikTok) across Vivaldi, Chrome, Samsung Internet, Brave, and Firefox.
 *
 * <p>Watches the visible browser URL bar via {@code TextView#setText(CharSequence, BufferType)}
 * (cached per view resource ID), focus loss, and {@code Activity} lifecycle callbacks. Configured
 * domains are fetched privately through {@link LocalSummaryProvider} rather than world-readable
 * {@code Settings.Global}.
 */
public final class PausePointBrowserHook {

    private static final String TAG = "S23Enhancer";

    public static final Set<String> TARGET_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.vivaldi.browser",
                    "com.android.chrome",
                    "com.sec.android.app.sbrowser",
                    "com.brave.browser",
                    "org.mozilla.firefox"
            )));

    private static final Set<String> URL_BAR_RESOURCE_NAMES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "url_bar",
                    "location_bar_edit_text",
                    "mozac_browser_toolbar_url_view",
                    "omnibox_url_bar",
                    "url_field",
                    "address_bar"
            )));

    private static final String OTHER_SITE_KEY = "0:web:_other_";
    private static final long EVAL_DEBOUNCE_MS = 120L;
    private static final long CLOSE_GRACE_MS = 6_000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final PausePointPolicy POLICY = new PausePointPolicy();
    private static final ConcurrentHashMap<Integer, Boolean> URL_BAR_ID_CACHE = new ConcurrentHashMap<>();
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);

    private static volatile boolean sInitialized;
    private static volatile boolean sObserverRegistered;
    private static volatile boolean sProceedReceiverRegistered;
    private static volatile boolean sScreenOffReceiverRegistered;
    private static volatile boolean sEnabled;
    private static volatile Set<String> sDomains = Collections.emptySet();
    private static volatile String sBrowserPkg;
    private static volatile WeakReference<TextView> sLastUrlBar = new WeakReference<>(null);
    private static volatile WeakReference<Activity> sCurrentActivity = new WeakReference<>(null);
    private static volatile int sResumedCount;
    private static volatile String sClosedGraceTarget;
    private static volatile long sClosedGraceUntilMs;
    private static volatile WeakReference<Context> sPendingEvalCtx = new WeakReference<>(null);
    private static volatile CharSequence sPendingEvalText;

    private static final Runnable sPendingEvalRunnable = () -> {
        Context c = sPendingEvalCtx.get();
        CharSequence t = sPendingEvalText;
        sPendingEvalText = null;
        if (c != null) {
            evaluateUrlTextNow(c, t);
        }
    };

    private PausePointBrowserHook() {
    }

    public static boolean isTargetPackage(String pkg) {
        return pkg != null && TARGET_PACKAGES.contains(pkg);
    }

    /** Pure-JVM check identifying browser URL bar view resource entry names. */
    public static boolean isUrlBarResourceName(String entryName) {
        return entryName != null && URL_BAR_RESOURCE_NAMES.contains(entryName);
    }

    public static boolean install(HookEntry entry, ClassLoader cl, String browserPkg) {
        if (!isTargetPackage(browserPkg)) return false;
        if (!INSTALLED.compareAndSet(false, true)) return true;
        sBrowserPkg = browserPkg;

        try {
            Method appOnCreate = HookEntry.findMethod(Application.class, "onCreate");
            if (appOnCreate != null) {
                entry.hook(appOnCreate).intercept(chain -> {
                    Object res = chain.proceed();
                    Object self = chain.getThisObject();
                    if (self instanceof Context) {
                        ensureInitialized((Context) self);
                    }
                    return res;
                });
            }
        } catch (Throwable t) {
            Log.w(TAG, "PausePointBrowserHook Application.onCreate hook failed: " + t);
        }

        try {
            Method setText = HookEntry.findMethod(
                    TextView.class, "setText", CharSequence.class, TextView.BufferType.class);
            if (setText != null) {
                entry.hook(setText).intercept(chain -> {
                    Object res = chain.proceed();
                    Object self = chain.getThisObject();
                    if (self instanceof TextView && chain.getArgs().size() > 0) {
                        TextView tv = (TextView) self;
                        if (isUrlBarView(tv)
                                && tv.isShown()
                                && tv.getWindowVisibility() == View.VISIBLE) {
                            sLastUrlBar = new WeakReference<>(tv);
                            if (!tv.hasFocus()) {
                                Object textArg = chain.getArg(0);
                                scheduleUrlEval(tv.getContext(),
                                        textArg instanceof CharSequence ? (CharSequence) textArg : tv.getText());
                            }
                        }
                    }
                    return res;
                });
            }
        } catch (Throwable t) {
            Log.w(TAG, "PausePointBrowserHook TextView.setText hook failed: " + t);
            return false;
        }

        try {
            Method onFocusChanged = HookEntry.findMethod(
                    TextView.class, "onFocusChanged", boolean.class, int.class, Rect.class);
            if (onFocusChanged != null) {
                entry.hook(onFocusChanged).intercept(chain -> {
                    Object res = chain.proceed();
                    Object self = chain.getThisObject();
                    if (self instanceof TextView
                            && chain.getArgs().size() > 0
                            && Boolean.FALSE.equals(chain.getArg(0))) {
                        TextView tv = (TextView) self;
                        if (isUrlBarView(tv) && tv.isShown() && tv.getWindowVisibility() == View.VISIBLE) {
                            sLastUrlBar = new WeakReference<>(tv);
                            scheduleUrlEval(tv.getContext(), tv.getText());
                        }
                    }
                    return res;
                });
            }
        } catch (Throwable ignored) {
        }

        try {
            Method onResume = HookEntry.findMethod(Activity.class, "onResume");
            if (onResume != null) {
                entry.hook(onResume).intercept(chain -> {
                    Object res = chain.proceed();
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        Activity act = (Activity) self;
                        sResumedCount++;
                        sCurrentActivity = new WeakReference<>(act);
                        ensureInitialized(act);
                        MAIN.postDelayed(() -> recheckActiveUrlBar(act), 150L);
                    }
                    return res;
                });
            }
        } catch (Throwable ignored) {
        }

        try {
            Method onStop = HookEntry.findMethod(Activity.class, "onStop");
            if (onStop != null) {
                entry.hook(onStop).intercept(chain -> {
                    Object res = chain.proceed();
                    sResumedCount = Math.max(0, sResumedCount - 1);
                    if (sResumedCount == 0) {
                        POLICY.onVisiblePackages(
                                Collections.singleton(OTHER_SITE_KEY),
                                SystemClock.elapsedRealtime());
                    }
                    return res;
                });
            }
        } catch (Throwable ignored) {
        }

        try {
            Method onFocus = HookEntry.findMethod(Activity.class, "onWindowFocusChanged", boolean.class);
            if (onFocus != null) {
                entry.hook(onFocus).intercept(chain -> {
                    Object res = chain.proceed();
                    Object self = chain.getThisObject();
                    if (self instanceof Activity
                            && chain.getArgs().size() > 0
                            && Boolean.TRUE.equals(chain.getArg(0))) {
                        recheckActiveUrlBar((Activity) self);
                    }
                    return res;
                });
            }
        } catch (Throwable ignored) {
        }

        Context ctx = entry.appContext();
        if (ctx != null) {
            ensureInitialized(ctx);
        }
        Log.i(TAG, "PausePointBrowserHook installed in " + browserPkg);
        return true;
    }

    private static boolean isUrlBarView(TextView tv) {
        int id = tv.getId();
        if (id == View.NO_ID) return false;
        Boolean cached = URL_BAR_ID_CACHE.get(id);
        if (cached != null) return cached;
        boolean match = false;
        try {
            String entry = tv.getResources().getResourceEntryName(id);
            match = isUrlBarResourceName(entry);
        } catch (Resources.NotFoundException ignored) {
        } catch (Throwable ignored) {
        }
        URL_BAR_ID_CACHE.put(id, match);
        return match;
    }

    private static void recheckActiveUrlBar(Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        TextView tv = sLastUrlBar.get();
        if (tv == null || tv.hasFocus() || !tv.isShown() || tv.getWindowVisibility() != View.VISIBLE) {
            return;
        }
        IBinder tvToken = tv.getWindowToken();
        if (tvToken == null || act.getWindow() == null || act.getWindow().getDecorView() == null) {
            return;
        }
        if (tvToken != act.getWindow().getDecorView().getWindowToken()) {
            return;
        }
        scheduleUrlEval(act, tv.getText());
    }

    private static void scheduleUrlEval(Context ctx, CharSequence text) {
        if (ctx == null) return;
        sPendingEvalCtx = new WeakReference<>(ctx.getApplicationContext() != null
                ? ctx.getApplicationContext() : ctx);
        sPendingEvalText = text;
        MAIN.removeCallbacks(sPendingEvalRunnable);
        MAIN.postDelayed(sPendingEvalRunnable, EVAL_DEBOUNCE_MS);
    }

    private static void evaluateUrlTextNow(Context ctx, CharSequence text) {
        if (ctx == null) return;
        if (!sInitialized) ensureInitialized(ctx);
        if (!sEnabled || sDomains.isEmpty()) return;

        long now = SystemClock.elapsedRealtime();
        String host = PausePointPolicy.extractHost(text);
        if (host == null) {
            POLICY.onVisiblePackages(Collections.singleton(OTHER_SITE_KEY), now);
            return;
        }

        String matched = PausePointPolicy.matchDomain(host, sDomains);
        Set<String> visible = new LinkedHashSet<>();
        if (matched != null) {
            String target = PausePointPolicy.WEB_TARGET_PREFIX + matched;
            if (target.equals(sClosedGraceTarget) && now < sClosedGraceUntilMs) {
                return;
            }
            if (sClosedGraceTarget != null && !target.equals(sClosedGraceTarget)) {
                sClosedGraceTarget = null;
                sClosedGraceUntilMs = 0L;
            }
            visible.add(AppLockPolicy.userPackageKey(0, target));
        } else {
            sClosedGraceTarget = null;
            sClosedGraceUntilMs = 0L;
            visible.add(OTHER_SITE_KEY);
        }

        PausePointPolicy.PromptRequest req = POLICY.onVisiblePackages(visible, now);
        if (req != null) {
            launchPauseScreenWithNonce(ctx, req.packageName, req.nonce);
        }
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private static void ensureInitialized(Context anyCtx) {
        if (sInitialized || !AppLockHook.isUsableAppContext(anyCtx)) return;
        synchronized (PausePointBrowserHook.class) {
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
                    long token = Binder.clearCallingIdentity();
                    try {
                        for (String key : new String[]{
                                PausePointPolicy.PREF_ENABLED,
                                PausePointPolicy.PREF_COOLDOWN_MINUTES
                        }) {
                            Uri uri = Settings.Global.getUriFor(SettingsMirror.PREFIX + key);
                            if (uri != null) {
                                ctx.getContentResolver().registerContentObserver(uri, false, observer);
                            }
                        }
                        ctx.getContentResolver().registerContentObserver(
                                LocalSummaryProvider.WEBSITES_URI, false, observer);
                        sObserverRegistered = true;
                    } finally {
                        Binder.restoreCallingIdentity(token);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "PausePointBrowserHook observer failed: " + t.getMessage());
                }
            }

            if (!sProceedReceiverRegistered) {
                try {
                    BroadcastReceiver proceedReceiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context c, Intent intent) {
                            String action = intent.getAction();
                            int userId = intent.getIntExtra(PausePointPolicy.EXTRA_USER_ID, 0);
                            String target = intent.getStringExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE);
                            String nonce = intent.getStringExtra(PausePointPolicy.EXTRA_NONCE);
                            long now = SystemClock.elapsedRealtime();
                            if (PausePointPolicy.ACTION_PROCEED.equals(action)) {
                                int grantMin = intent.getIntExtra(PausePointPolicy.EXTRA_GRANT_MINUTES, -1);
                                sClosedGraceTarget = null;
                                sClosedGraceUntilMs = 0L;
                                POLICY.onProceed(userId, target, nonce, grantMin, now);
                            } else if (PausePointPolicy.ACTION_CLOSE.equals(action)) {
                                POLICY.onClose(userId, target, nonce);
                                sClosedGraceTarget = target;
                                sClosedGraceUntilMs = now + CLOSE_GRACE_MS;
                                MAIN.post(() -> {
                                    Activity act = sCurrentActivity.get();
                                    if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                                        try {
                                            Method getDisp = act.getClass().getMethod("getOnBackPressedDispatcher");
                                            Object disp = getDisp.invoke(act);
                                            if (disp != null) {
                                                disp.getClass().getMethod("onBackPressed").invoke(disp);
                                            }
                                        } catch (Throwable ignored) {
                                            try {
                                                @SuppressWarnings("deprecation")
                                                Runnable unused = null;
                                                act.onBackPressed();
                                            } catch (Throwable ignored2) {
                                            }
                                        }
                                    }
                                });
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
                    sProceedReceiverRegistered = true;
                } catch (Throwable t) {
                    Log.w(TAG, "PausePointBrowserHook proceed receiver failed: " + t.getMessage());
                }
            }

            if (!sScreenOffReceiverRegistered) {
                try {
                    BroadcastReceiver screenOffReceiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context c, Intent intent) {
                            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                                sClosedGraceTarget = null;
                                sClosedGraceUntilMs = 0L;
                                POLICY.onScreenOff();
                            }
                        }
                    };
                    IntentFilter offFilter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
                    if (Build.VERSION.SDK_INT >= 33) {
                        ctx.registerReceiver(screenOffReceiver, offFilter, Context.RECEIVER_NOT_EXPORTED);
                    } else {
                        ctx.registerReceiver(screenOffReceiver, offFilter);
                    }
                    sScreenOffReceiverRegistered = true;
                } catch (Throwable t) {
                    Log.w(TAG, "PausePointBrowserHook screen-off receiver failed: " + t.getMessage());
                }
            }

            if (configOk && sObserverRegistered && sProceedReceiverRegistered && sScreenOffReceiverRegistered) {
                sInitialized = true;
            }
        }
    }

    private static boolean refreshConfig(Context ctx) {
        long token = Binder.clearCallingIdentity();
        final boolean enabled;
        final int cooldown;
        try {
            enabled = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PausePointPolicy.PREF_ENABLED, 0) != 0;
            cooldown = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PausePointPolicy.PREF_COOLDOWN_MINUTES,
                    PausePointPolicy.DEFAULT_COOLDOWN_MINUTES);
        } catch (Throwable t) {
            Log.w(TAG, "PausePointBrowserHook refreshConfig failed: " + t.getMessage());
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        sEnabled = enabled;
        POLICY.updateConfig(enabled, toWebTargets(sDomains), cooldown);

        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        BixbySummaryBridge.runAsync(() -> {
            String csv = "";
            try {
                Bundle res = appCtx.getContentResolver().call(
                        LocalSummaryProvider.URI,
                        LocalSummaryProvider.METHOD_PAUSE_POINT_WEBSITES,
                        null,
                        null);
                if (res != null && res.getBoolean(LocalSummaryProvider.RES_OK, false)) {
                    String val = res.getString(LocalSummaryProvider.RES_WEBSITES);
                    if (val != null) csv = val;
                }
            } catch (Throwable t) {
                Log.w(TAG, "PausePointBrowserHook website fetch failed: " + t.getMessage());
                return;
            }
            Set<String> domains = PausePointPolicy.parseDomains(csv);
            sDomains = domains;
            POLICY.updateConfig(sEnabled, toWebTargets(domains), cooldown);
            Log.i(TAG, "PausePointBrowserHook config: enabled=" + sEnabled
                    + ", cooldown=" + cooldown + ", domains=" + domains.size());
        });
        return true;
    }

    private static Set<String> toWebTargets(Set<String> domains) {
        Set<String> webTargets = new HashSet<>();
        for (String d : domains) {
            String wt = PausePointPolicy.webTarget(d);
            if (wt != null) webTargets.add(wt);
        }
        return webTargets;
    }

    private static void launchPauseScreenWithNonce(Context ctx, String webTarget, String nonce) {
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        BixbySummaryBridge.runAsync(() -> {
            boolean ok = false;
            try {
                Bundle extras = new Bundle();
                extras.putString(LocalSummaryProvider.ARG_PACKAGE, webTarget);
                extras.putString(LocalSummaryProvider.ARG_NONCE, nonce);
                extras.putInt(LocalSummaryProvider.ARG_USER_ID, 0);
                Bundle res = appCtx.getContentResolver().call(
                        LocalSummaryProvider.URI,
                        LocalSummaryProvider.METHOD_PAUSE_POINT_NONCE,
                        null,
                        extras);
                ok = res != null && res.getBoolean(LocalSummaryProvider.RES_OK, false);
            } catch (Throwable t) {
                Log.w(TAG, "PausePointBrowserHook nonce register failed: " + t.getMessage());
            }
            if (ok) {
                MAIN.post(() -> launchPauseScreen(appCtx, webTarget, nonce));
            }
        });
    }

    private static void launchPauseScreen(Context ctx, String webTarget, String nonce) {
        try {
            Log.i(TAG, "PausePointBrowserHook launching pause screen");
            Intent intent = new Intent();
            intent.setClassName(AppLockPolicy.SELF_PACKAGE,
                    "com.s23.enhancements.ui.PausePointActivity");
            intent.putExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE, webTarget);
            intent.putExtra(PausePointPolicy.EXTRA_ORIGIN_PACKAGE, sBrowserPkg);
            intent.putExtra(PausePointPolicy.EXTRA_NONCE, nonce);
            intent.putExtra(PausePointPolicy.EXTRA_USER_ID, 0);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            ctx.startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "PausePointBrowserHook launch failed: " + t.getMessage());
        }
    }
}
