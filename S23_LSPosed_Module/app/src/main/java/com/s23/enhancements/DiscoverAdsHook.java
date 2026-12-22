package com.s23.enhancements;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Removes ads and sponsored cards from the Google Discover feed inside the Google app
 * ({@code com.google.android.googlequicksearchbox}) — covering both the standalone Google app
 * and the One UI / launcher {@code -1} Discover panel.
 *
 * <p>Uses {@link DexStringFinder} (zero external dependencies) to resolve the Discover stream
 * slice container class (matching {@code "WithContent(sessionRepresentation="}) once per Google
 * app update, caches it in app-private SharedPreferences, and filters out any slice whose card
 * keys/strings contain {@code "feedads"} before RecyclerView binds it (no flicker or blank gaps).
 */
public final class DiscoverAdsHook {

    private static final String TAG = "S23Enhancer";

    public static final String TARGET_PACKAGE = "com.google.android.googlequicksearchbox";
    public static final String PREF_HIDE_ADS = PrefKeys.DISCOVER_HIDE_ADS;
    private static final String DEX_CACHE_PREFS = "s23enh_discover_dex_cache";

    private static final String AD_NAMESPACE_TOKEN = "feedads";
    private static final int CARD_SCAN_MAX_DEPTH = 4;
    private static final int CARD_SCAN_MAX_NODES = 300;
    private static final int SNAPSHOT_SLOTS = 8;
    private static final int MAX_COUNTED_AD_REFS = 500;
    private static final Object SNAPSHOT_LOCK = new Object();

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean OBSERVER_REGISTERED = new AtomicBoolean(false);
    private static final AtomicBoolean DYNAMIC_STARTED = new AtomicBoolean(false);
    private static final AtomicBoolean DYNAMIC_INSTALLED = new AtomicBoolean(false);
    private static final AtomicInteger BLOCKED_COUNT = new AtomicInteger(0);

    private static final Map<Class<?>, Field[]> REF_FIELDS_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> COUNTED_AD_REFS =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static volatile boolean sHideAds;
    private static volatile boolean sPrefsLoaded;
    private static volatile Snapshot[] sSnapshots = new Snapshot[0];

    private static final class Snapshot {
        final List<?> source;
        final List<Object> filtered;

        Snapshot(List<?> source, List<Object> filtered) {
            this.source = source;
            this.filtered = filtered;
        }
    }

    private DiscoverAdsHook() {
    }

    public static boolean isTargetPackage(String pkg) {
        return TARGET_PACKAGE.equals(pkg);
    }

    /** Pure-JVM check: skips hotword/isolated sandbox helper processes. */
    public static boolean shouldHookProcess(String processName) {
        if (processName == null || processName.isEmpty()) return true;
        return !processName.contains("trusted_disable_art_image")
                && !processName.endsWith(":interactor")
                && !processName.endsWith(":crash_report");
    }

    /** Pure-JVM check: returns true for Google Discover feed ad namespace tokens. */
    public static boolean isAdCardString(String value) {
        if (value == null || value.isEmpty()) return false;
        return value.toLowerCase(Locale.ROOT).contains(AD_NAMESPACE_TOKEN);
    }

    public static boolean install(HookEntry entry, ClassLoader cl, String processName) {
        if (!shouldHookProcess(processName)) {
            return false;
        }
        if (!INSTALLED.compareAndSet(false, true)) return true;

        ensurePrefs(entry.appContext());
        int ok = 0;
        try {
            Method onCreate = HookEntry.findMethod(Application.class, "onCreate");
            if (onCreate != null) {
                entry.hook(onCreate).intercept(chain -> {
                    Object res = chain.proceed();
                    if (chain.getThisObject() instanceof Application) {
                        Application app = (Application) chain.getThisObject();
                        ensurePrefs(app);
                        ClassLoader appCl = app.getClassLoader() != null ? app.getClassLoader() : cl;
                        ensureDynamicHook(entry, appCl, app);
                    }
                    return res;
                });
                ok = 1;
            }
        } catch (Throwable t) {
            Log.w(TAG, "DiscoverAdsHook Application.onCreate hook failed: " + t);
        }
        try {
            Method onResume = HookEntry.findMethod(Activity.class, "onResume");
            if (onResume != null) {
                entry.hook(onResume).intercept(chain -> {
                    Object res = chain.proceed();
                    if (chain.getThisObject() instanceof Activity) {
                        Activity act = (Activity) chain.getThisObject();
                        if (!sPrefsLoaded) ensurePrefs(act);
                        ClassLoader actCl = act.getClassLoader() != null ? act.getClassLoader() : cl;
                        ensureDynamicHook(entry, actCl, act);
                    }
                    return res;
                });
                ok = 1;
            }
        } catch (Throwable t) {
            Log.w(TAG, "DiscoverAdsHook Activity.onResume hook failed: " + t);
        }

        // Also attempt immediate install when Application context is already available.
        Context appCtx = entry.appContext();
        if (appCtx != null) {
            ensureDynamicHook(entry, cl, appCtx);
        }
        Log.i(TAG, "DiscoverAdsHook installed in " + processName + " (ok=" + ok + ")");
        return ok > 0;
    }

    private static void ensurePrefs(Context ctx) {
        if (ctx == null) return;
        if (OBSERVER_REGISTERED.compareAndSet(false, true)) {
            boolean ok = refreshPrefs(ctx);
            if (!ok) {
                OBSERVER_REGISTERED.set(false);
                return;
            }
            Handler handler = new Handler(Looper.getMainLooper());
            ContentObserver observer = new ContentObserver(handler) {
                @Override
                public void onChange(boolean selfChange) {
                    refreshPrefs(ctx);
                }
            };
            long token = Binder.clearCallingIdentity();
            try {
                Uri uri = Settings.Global.getUriFor(SettingsMirror.PREFIX + PREF_HIDE_ADS);
                if (uri != null) {
                    ctx.getContentResolver().registerContentObserver(uri, false, observer);
                }
            } catch (Throwable t) {
                Log.w(TAG, "DiscoverAdsHook observer failed: " + t);
                OBSERVER_REGISTERED.set(false);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        } else if (!sPrefsLoaded) {
            refreshPrefs(ctx);
        }
    }

    private static boolean refreshPrefs(Context ctx) {
        long token = Binder.clearCallingIdentity();
        try {
            boolean ha = Settings.Global.getInt(
                    ctx.getContentResolver(), SettingsMirror.PREFIX + PREF_HIDE_ADS, 0) != 0;
            boolean changed = sPrefsLoaded && (sHideAds != ha);
            sHideAds = ha;
            boolean first = !sPrefsLoaded;
            sPrefsLoaded = true;
            if (changed) {
                synchronized (SNAPSHOT_LOCK) {
                    sSnapshots = new Snapshot[0];
                }
            }
            if (first) {
                Log.i(TAG, "DiscoverAdsHook prefs loaded: hideAds=" + ha);
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "DiscoverAdsHook refreshPrefs failed: " + t);
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static boolean hideAds(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry.appContext());
        return sPrefsLoaded ? sHideAds : entry.isPref(PREF_HIDE_ADS, false);
    }

    private static void ensureDynamicHook(HookEntry entry, ClassLoader cl, Context ctx) {
        if (ctx == null || DYNAMIC_INSTALLED.get()) return;
        Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (!DYNAMIC_STARTED.compareAndSet(false, true)) return;

        final String sourceDir = appCtx.getApplicationInfo().sourceDir;
        if (sourceDir == null || sourceDir.isEmpty()) {
            DYNAMIC_STARTED.set(false);
            return;
        }
        final String sig = appVersionSignature(appCtx);
        try {
            SharedPreferences sp = appCtx.getSharedPreferences(DEX_CACHE_PREFS, Context.MODE_PRIVATE);
            if (sig != null && sig.equals(sp.getString("sig", null))) {
                String cachedCls = sp.getString("cls", null);
                if (cachedCls != null && !cachedCls.isEmpty()) {
                    installStreamHook(entry, cl, cachedCls);
                    return;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "DiscoverAdsHook dex cache read failed: " + t);
        }

        Thread t = new Thread(() -> {
            try {
                long t0 = SystemClock.uptimeMillis();
                String streamCls = DexStringFinder.resolveDiscoverStreamClass(sourceDir);
                long dt = SystemClock.uptimeMillis() - t0;
                Log.i(TAG, "DiscoverAdsHook: scanned Google App DEX in " + dt + " ms -> " + streamCls);
                if (streamCls == null || streamCls.isEmpty()) {
                    DYNAMIC_STARTED.set(false);
                    return;
                }
                if (sig != null) {
                    try {
                        appCtx.getSharedPreferences(DEX_CACHE_PREFS, Context.MODE_PRIVATE)
                                .edit()
                                .putString("sig", sig)
                                .putString("cls", streamCls)
                                .apply();
                    } catch (Throwable ignored) {
                    }
                }
                installStreamHook(entry, cl, streamCls);
            } catch (Throwable ex) {
                Log.w(TAG, "DiscoverAdsHook scan failed: " + ex);
                DYNAMIC_STARTED.set(false);
            }
        }, "s23enh-discover-dex");
        t.setDaemon(true);
        t.start();
    }

    private static String appVersionSignature(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(TARGET_PACKAGE, 0);
            long vc = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode() : pi.versionCode;
            return vc + ":" + pi.lastUpdateTime;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void installStreamHook(HookEntry entry, ClassLoader cl, String className) {
        if (!DYNAMIC_INSTALLED.compareAndSet(false, true)) return;
        try {
            Class<?> cls = cl.loadClass(className);
            int hooked = 0;
            for (Method m : cls.getDeclaredMethods()) {
                if (m.getParameterTypes().length == 0
                        && List.class.isAssignableFrom(m.getReturnType())
                        && !Modifier.isStatic(m.getModifiers())) {
                    entry.hook(m).intercept(chain -> {
                        Object res = chain.proceed();
                        if (!hideAds(entry) || !(res instanceof List)) return res;
                        List<?> items = (List<?>) res;
                        if (items.isEmpty()) return res;

                        Snapshot[] snaps = sSnapshots;
                        for (Snapshot s : snaps) {
                            if (s.source == items) return s.filtered;
                        }

                        List<Object> filtered = filterAdSlices(items);
                        synchronized (SNAPSHOT_LOCK) {
                            Snapshot[] cur = sSnapshots;
                            Snapshot[] next = new Snapshot[Math.min(cur.length + 1, SNAPSHOT_SLOTS)];
                            next[0] = new Snapshot(items, filtered);
                            System.arraycopy(cur, 0, next, 1, next.length - 1);
                            sSnapshots = next;
                        }
                        return filtered;
                    });
                    hooked++;
                    Log.i(TAG, "DiscoverAdsHook: hooked stream method " + className + "." + m.getName() + "()");
                }
            }
            if (hooked == 0) {
                Log.w(TAG, "DiscoverAdsHook: no ()->List method found on " + className);
                DYNAMIC_INSTALLED.set(false);
            }
        } catch (Throwable t) {
            Log.w(TAG, "DiscoverAdsHook hook failed on " + className + ": " + t);
            DYNAMIC_INSTALLED.set(false);
        }
    }

    private static List<Object> filterAdSlices(List<?> items) {
        List<Object> out = new ArrayList<>(items.size());
        int dropped = 0;
        for (Object item : items) {
            if (item == null) {
                out.add(null);
                continue;
            }
            String adHit = findAdToken(item);
            if (adHit != null) {
                dropped++;
                String dedupKey = item.getClass().getSimpleName() + ":" + adHit;
                if (COUNTED_AD_REFS.size() >= MAX_COUNTED_AD_REFS) {
                    COUNTED_AD_REFS.clear();
                }
                if (COUNTED_AD_REFS.add(dedupKey)) {
                    int total = BLOCKED_COUNT.incrementAndGet();
                    if (total <= 12 || total % 10 == 0) {
                        Log.i(TAG, "DiscoverAdsHook: blocked ad card #" + total + " (" + adHit + ")");
                    }
                }
                continue;
            }
            out.add(item);
        }
        return dropped == 0 ? (List<Object>) items : out;
    }

    /**
     * Breadth-first bounded scan over an item's object graph for any string containing
     * {@code "feedads"} (Google Discover's internal ad slice namespace).
     */
    private static String findAdToken(Object root) {
        if (root == null) return null;
        if (root instanceof CharSequence) {
            String s = root.toString();
            return isAdCardString(s) ? truncate(s) : null;
        }
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{root, 0});
        visited.add(root);
        int nodes = 0;

        while (!queue.isEmpty() && nodes < CARD_SCAN_MAX_NODES) {
            Object[] cur = queue.poll();
            Object obj = cur[0];
            int depth = (Integer) cur[1];
            nodes++;

            if (obj instanceof CharSequence) {
                String s = obj.toString();
                if (isAdCardString(s)) return truncate(s);
                continue;
            }
            if (depth >= CARD_SCAN_MAX_DEPTH) continue;

            if (obj instanceof Iterable) {
                for (Object elem : (Iterable<?>) obj) {
                    if (elem != null && shouldDescend(elem) && visited.add(elem)) {
                        queue.add(new Object[]{elem, depth + 1});
                    }
                }
                continue;
            }
            if (obj instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) obj).entrySet()) {
                    Object k = e.getKey();
                    Object v = e.getValue();
                    if (k != null && shouldDescend(k) && visited.add(k)) {
                        queue.add(new Object[]{k, depth + 1});
                    }
                    if (v != null && shouldDescend(v) && visited.add(v)) {
                        queue.add(new Object[]{v, depth + 1});
                    }
                }
                continue;
            }
            Class<?> cls = obj.getClass();
            if (cls.isArray()) {
                if (cls.getComponentType() != null && !cls.getComponentType().isPrimitive()) {
                    Object[] arr = (Object[]) obj;
                    int lim = Math.min(arr.length, 32);
                    for (int i = 0; i < lim; i++) {
                        Object elem = arr[i];
                        if (elem != null && shouldDescend(elem) && visited.add(elem)) {
                            queue.add(new Object[]{elem, depth + 1});
                        }
                    }
                }
                continue;
            }
            String name = cls.getName();
            if (name.startsWith("java.") || name.startsWith("javax.")
                    || name.startsWith("android.") || name.startsWith("kotlin.")) {
                continue;
            }
            for (Field f : getRefFields(cls)) {
                try {
                    Object val = f.get(obj);
                    if (val == null) continue;
                    if (val instanceof CharSequence) {
                        String s = val.toString();
                        if (isAdCardString(s)) return truncate(s);
                    } else if (shouldDescend(val) && visited.add(val)) {
                        queue.add(new Object[]{val, depth + 1});
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static boolean shouldDescend(Object val) {
        if (val instanceof CharSequence) return true;
        Class<?> c = val.getClass();
        if (c.isPrimitive() || c.isEnum() || Number.class.isAssignableFrom(c)
                || c == Boolean.class || c == Character.class || c == Class.class) {
            return false;
        }
        return true;
    }

    private static Field[] getRefFields(Class<?> cls) {
        Field[] cached = REF_FIELDS_CACHE.get(cls);
        if (cached != null) return cached;
        List<Field> list = new ArrayList<>();
        Class<?> c = cls;
        int levels = 0;
        while (c != null && c != Object.class && levels < 4) {
            String name = c.getName();
            if (name.startsWith("java.") || name.startsWith("android.")) break;
            for (Field f : c.getDeclaredFields()) {
                int mod = f.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isTransient(mod)) continue;
                Class<?> ft = f.getType();
                if (ft.isPrimitive() || ft.isEnum()) continue;
                f.setAccessible(true);
                list.add(f);
            }
            c = c.getSuperclass();
            levels++;
        }
        Field[] arr = list.toArray(new Field[0]);
        REF_FIELDS_CACHE.put(cls, arr);
        return arr;
    }

    private static String truncate(String s) {
        return s.length() <= 80 ? s : s.substring(0, 80) + "...";
    }
}
