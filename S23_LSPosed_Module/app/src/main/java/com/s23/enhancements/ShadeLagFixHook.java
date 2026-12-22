/*
 * Ported from ShadeSwitch (https://github.com/supermegadude/ShadeSwitch), a modified fork of
 * cybr47/ShadeSwitch, based on Samsung QS Lag Fix. Licensed under the Apache License, Version 2.0.
 */
package com.s23.enhancements;

import android.app.Application;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.util.Log;
import android.util.LruCache;
import android.view.View;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SystemUI hook reducing Quick Settings and media-player shade lag (Flagship Silk preset):
 * 1. Raises {@code stepX} in Samsung's legacy & One UI 9 colourful media wave renderers.
 * 2. Caps colourful media wave path recomputation at 60 fps via {@link RenderNode} replay.
 * 3. Caches album-art color extraction results per bitmap generation ID.
 * 4. Caches decoded QuickStar custom tile bitmaps by content file inode/mtime stamp.
 */
public final class ShadeLagFixHook {

    private static final String TAG = "S23Enhancer";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final String CLS_LEGACY_RENDERER =
            "com.android.systemui.media.audiovisseekbar.renderer.track.auto.MultiWaveAreaTrackRenderer";
    private static final String CLS_COLORFUL_RENDERER =
            "com.android.systemui.media.colorfulwave.renderer.MultiWaveAreaTrackRenderer";
    private static final String CLS_COLORFUL_STYLE =
            "com.android.systemui.media.colorfulwave.renderer.MultiWaveAreaTrackRenderer$WaveStyle";
    private static final String CLS_WAVE_DRAWABLE =
            "com.android.systemui.media.colorfulwave.WaveSeekbarProgressDrawable";
    private static final String CLS_WAVE_VIEW =
            "com.android.systemui.media.colorfulwave.WaveView";
    private static final String CLS_MEDIA_COLOR_EXTRACTOR =
            "com.android.systemui.media.MediaShaderColorExtractor";
    private static final String CLS_QS_SCENE_VIEW_MODEL =
            "com.android.systemui.samsung.quicksetting.ui.panel.QuickSettingSceneViewModel";

    private static final int COLOR_CACHE_MAX = 8;
    private static final int TILE_CACHE_MAX_BYTES = 24 * 1024 * 1024;
    private static final int TILE_CACHE_MAX_ENTRIES = 16;

    private static volatile boolean sInstalled;
    private static volatile boolean sInitialized;
    private static volatile boolean sEnabled;
    private static volatile Context sAppContext;

    private static final Object STEP_LOCK = new Object();
    private static final Map<Object, Integer> sLegacySteps = new WeakHashMap<>();
    private static final Map<Object, Integer> sColorfulSteps = new WeakHashMap<>();
    private static volatile Field sLegacyStepField;
    private static volatile Field sColorfulStepField;

    private static final class WaveSlot {
        RenderNode node;
        long lastRedrawNanos;
        int width;
        int height;
    }

    private static final Map<Object, WaveSlot> sWaveSlots = new WeakHashMap<>();
    private static final Map<Class<?>, Field> sPlayingFields = new ConcurrentHashMap<>();
    private static final Set<Class<?>> sNoPlayingFields = ConcurrentHashMap.newKeySet();

    private static final class ColorEntry {
        final WeakReference<Bitmap> bitmap;
        final int generationId;
        final Object colors;

        ColorEntry(Bitmap bmp, int generationId, Object colors) {
            this.bitmap = new WeakReference<>(bmp);
            this.generationId = generationId;
            this.colors = colors;
        }
    }

    private static final Map<Integer, ColorEntry> sColorCache = new HashMap<>();

    private static final class TileImageEntry {
        final String stamp;
        final Bitmap bitmap;
        final int bytes;

        TileImageEntry(String stamp, Bitmap bitmap, int bytes) {
            this.stamp = stamp;
            this.bitmap = bitmap;
            this.bytes = bytes;
        }
    }

    private static final LruCache<String, TileImageEntry> sTileImageCache =
            new LruCache<>(TILE_CACHE_MAX_ENTRIES) {
                @Override
                protected int sizeOf(String key, TileImageEntry value) {
                    return 1;
                }

                @Override
                protected void entryRemoved(boolean evicted, String key,
                                            TileImageEntry oldValue, TileImageEntry newValue) {
                    if (oldValue != null) {
                        sTileCacheBytes = Math.max(0L, sTileCacheBytes - oldValue.bytes);
                    }
                }
            };
    private static long sTileCacheBytes;

    private ShadeLagFixHook() {
    }

    public static synchronized void install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null || cl == null) return;
        sInstalled = true;

        hookLegacyWave(entry, cl);
        hookColorfulWave(entry, cl);
        hookWaveFrameCap(entry, cl);
        hookMediaColorCache(entry, cl);
        hookTileImageCache(entry, cl);
        hookQsAnimatorDurationScale(entry);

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

    private static void ensureInitialized(Context anyCtx) {
        if (sInitialized || !AppLockHook.isUsableAppContext(anyCtx)) return;
        synchronized (ShadeLagFixHook.class) {
            if (sInitialized) return;
            Context ctx = anyCtx.getApplicationContext() != null
                    ? anyCtx.getApplicationContext() : anyCtx;
            if (!AppLockHook.isUsableAppContext(ctx)) return;
            sAppContext = ctx;

            boolean prefOk = refreshConfig(ctx);
            boolean obsOk = false;
            try {
                ContentObserver observer = new ContentObserver(MAIN) {
                    @Override
                    public void onChange(boolean selfChange, Uri uri) {
                        boolean prev = sEnabled;
                        if (refreshConfig(ctx) && prev != sEnabled) {
                            onEnabledToggled(sEnabled);
                        }
                    }
                };
                ctx.getContentResolver().registerContentObserver(
                        Settings.Global.getUriFor(SettingsMirror.PREFIX + ShadeLagFixPolicy.PREF_ENABLED),
                        false,
                        observer);
                obsOk = true;
            } catch (Throwable t) {
                Log.w(TAG, "ShadeLagFix observer setup failed: " + t.getMessage());
            }

            if (prefOk && obsOk) {
                sInitialized = true;
                Log.i(TAG, "ShadeLagFixHook initialized: enabled=" + sEnabled);
            }
        }
    }

    private static boolean refreshConfig(Context ctx) {
        try {
            sEnabled = Settings.Global.getInt(
                    ctx.getContentResolver(),
                    SettingsMirror.PREFIX + ShadeLagFixPolicy.PREF_ENABLED, 0) != 0;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "ShadeLagFix read pref failed: " + t.getMessage());
            return false;
        }
    }

    private static void onEnabledToggled(boolean enabled) {
        synchronized (STEP_LOCK) {
            applyTrackedSteps(sLegacySteps, sLegacyStepField, ShadeLagFixPolicy.LEGACY_STEP_X, enabled);
            applyTrackedSteps(sColorfulSteps, sColorfulStepField, ShadeLagFixPolicy.COLORFUL_STEP_X, enabled);
        }
        if (!enabled) {
            synchronized (sWaveSlots) {
                for (WaveSlot slot : sWaveSlots.values()) {
                    if (slot != null && slot.node != null) {
                        slot.node.discardDisplayList();
                        slot.node = null;
                    }
                }
                sWaveSlots.clear();
            }
            synchronized (sColorCache) {
                sColorCache.clear();
            }
            synchronized (sTileImageCache) {
                sTileImageCache.evictAll();
                sTileCacheBytes = 0L;
            }
        }
    }

    private static void applyTrackedSteps(
            Map<Object, Integer> tracked, Field stepField, int minStepX, boolean enabled) {
        if (stepField == null) return;
        Iterator<Map.Entry<Object, Integer>> it = tracked.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Object, Integer> e = it.next();
            Object instance = e.getKey();
            Integer orig = e.getValue();
            if (instance == null || orig == null) continue;
            try {
                stepField.setInt(instance, ShadeLagFixPolicy.effectiveStepX(orig, minStepX, enabled));
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------ 1. Media wave stepX

    private static void hookLegacyWave(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> rendererCls = cl.loadClass(CLS_LEGACY_RENDERER);
            Field step = rendererCls.getDeclaredField("stepX");
            step.setAccessible(true);
            sLegacyStepField = step;
            entry.hookConstructors(rendererCls, chain -> {
                Object res = chain.proceed();
                trackAndApplyStep(chain.getThisObject(), step, sLegacySteps, ShadeLagFixPolicy.LEGACY_STEP_X);
                return res;
            });
            Log.i(TAG, "Hooked legacy wave renderer stepX");
        } catch (Throwable ignored) {
        }
    }

    private static void hookColorfulWave(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> styleCls = cl.loadClass(CLS_COLORFUL_STYLE);
            Field step = styleCls.getDeclaredField("stepX");
            step.setAccessible(true);
            sColorfulStepField = step;
            entry.hookConstructors(styleCls, chain -> {
                Object res = chain.proceed();
                trackAndApplyStep(chain.getThisObject(), step, sColorfulSteps, ShadeLagFixPolicy.COLORFUL_STEP_X);
                return res;
            });
            Log.i(TAG, "Hooked colourful wave style stepX");

            try {
                Class<?> rendererCls = cl.loadClass(CLS_COLORFUL_RENDERER);
                entry.hookAllMethods(rendererCls, "setWaveStyles", chain -> {
                    if (!chain.getArgs().isEmpty()) {
                        applyToStyleCollection(chain.getArg(0), step);
                    }
                    return chain.proceed();
                });
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    private static void trackAndApplyStep(
            Object instance, Field stepField, Map<Object, Integer> tracked, int minStepX) {
        if (instance == null || stepField == null) return;
        try {
            int orig = stepField.getInt(instance);
            synchronized (STEP_LOCK) {
                Integer existing = tracked.get(instance);
                if (existing == null) {
                    tracked.put(instance, orig);
                } else {
                    orig = existing;
                }
            }
            if (sEnabled) {
                stepField.setInt(instance, ShadeLagFixPolicy.effectiveStepX(orig, minStepX, true));
            }
        } catch (Throwable ignored) {
        }
    }

    private static void applyToStyleCollection(Object arg, Field stepField) {
        if (arg instanceof Collection<?>) {
            for (Object item : (Collection<?>) arg) {
                trackAndApplyStep(item, stepField, sColorfulSteps, ShadeLagFixPolicy.COLORFUL_STEP_X);
            }
        } else if (arg instanceof Object[]) {
            for (Object item : (Object[]) arg) {
                trackAndApplyStep(item, stepField, sColorfulSteps, ShadeLagFixPolicy.COLORFUL_STEP_X);
            }
        }
    }

    // ------------------------------------------------------------ 2. Wave 60 fps RenderNode cap

    private static void hookWaveFrameCap(HookEntry entry, ClassLoader cl) {
        hookWaveDraw(entry, cl, CLS_WAVE_DRAWABLE, true);
        hookWaveDraw(entry, cl, CLS_WAVE_VIEW, false);
    }

    private static void hookWaveDraw(HookEntry entry, ClassLoader cl, String clsName, boolean drawable) {
        try {
            Class<?> type = cl.loadClass(clsName);
            Method draw = type.getDeclaredMethod(drawable ? "draw" : "onDraw", Canvas.class);
            draw.setAccessible(true);
            entry.hook(draw).intercept(chain -> {
                if (!sEnabled) return chain.proceed();
                Object self = chain.getThisObject();
                Object canvasObj = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if (!(canvasObj instanceof Canvas)) return chain.proceed();
                Canvas canvas = (Canvas) canvasObj;
                View host = drawable
                        ? (((Drawable) self).getCallback() instanceof View ? (View) ((Drawable) self).getCallback() : null)
                        : (self instanceof View ? (View) self : null);
                if (host == null || !canvas.isHardwareAccelerated() || host.isPressed() || !isWavePlaying(host)) {
                    return chain.proceed();
                }

                int width = Math.max(host.getWidth(), 1);
                int height = Math.max(host.getHeight(), 1);
                if (drawable && self instanceof Drawable) {
                    width = Math.max(((Drawable) self).getBounds().right, width);
                    height = Math.max(((Drawable) self).getBounds().bottom, height);
                }

                WaveSlot slot;
                synchronized (sWaveSlots) {
                    slot = sWaveSlots.get(self);
                    if (slot == null) {
                        slot = new WaveSlot();
                        sWaveSlots.put(self, slot);
                    }
                }

                long now = System.nanoTime();
                synchronized (slot) {
                    if (slot.node != null && slot.width == width && slot.height == height
                            && !ShadeLagFixPolicy.shouldRedrawWave(now, slot.lastRedrawNanos, ShadeLagFixPolicy.WAVE_FPS_CAP)) {
                        try {
                            canvas.drawRenderNode(slot.node);
                            // Pace the animation chain at WAVE_FPS_CAP instead of every vsync:
                            // stock keeps invalidating the collapsed shade at display rate
                            // while music plays, so per-vsync replay still costs a traversal.
                            host.postInvalidateDelayed(
                                    Math.max(1L, 1000L / ShadeLagFixPolicy.WAVE_FPS_CAP));
                            return null;
                        } catch (Throwable t) {
                            slot.node.discardDisplayList();
                            slot.node = null;
                            return chain.proceed();
                        }
                    }

                    if (slot.node != null && (slot.width != width || slot.height != height)) {
                        slot.node.discardDisplayList();
                    }
                    RenderNode node = slot.node != null ? slot.node : new RenderNode("S23EnhWave");
                    RecordingCanvas recording;
                    try {
                        node.setPosition(0, 0, width, height);
                        node.setClipToBounds(false);
                        recording = node.beginRecording(width, height);
                    } catch (Throwable t) {
                        node.discardDisplayList();
                        slot.node = null;
                        return chain.proceed();
                    }

                    Object result;
                    try {
                        result = chain.proceed(new Object[]{recording});
                    } finally {
                        node.endRecording();
                    }

                    try {
                        canvas.drawRenderNode(node);
                        slot.node = node;
                        slot.width = width;
                        slot.height = height;
                        slot.lastRedrawNanos = now;
                    } catch (Throwable t) {
                        node.discardDisplayList();
                        slot.node = null;
                    }
                    return result;
                }
            });
            Log.i(TAG, "Hooked " + type.getSimpleName() + "." + draw.getName() + " for 60 fps cap");
        } catch (Throwable ignored) {
        }
    }

    private static boolean isWavePlaying(View host) {
        Class<?> type = host.getClass();
        if (sNoPlayingFields.contains(type)) return false;
        Field f = sPlayingFields.get(type);
        if (f == null) {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    Field candidate = c.getDeclaredField("isWavePlaying");
                    if (candidate.getType() == boolean.class && !Modifier.isStatic(candidate.getModifiers())) {
                        candidate.setAccessible(true);
                        f = candidate;
                        break;
                    }
                } catch (NoSuchFieldException ignored) {
                }
            }
            if (f != null) {
                sPlayingFields.put(type, f);
            } else {
                sNoPlayingFields.add(type);
            }
        }
        if (f == null) return false;
        try {
            return f.getBoolean(host);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ------------------------------------------------------------ 2b. QS animator duration scale

    /**
     * Shortens QS/shade ValueAnimators so the expensive expand/collapse frames are fewer.
     * Only animators created from quicksetting/shade code are scaled (stack sniffing at
     * setup time, which is infrequent); everything else keeps its stock duration.
     */
    private static void hookQsAnimatorDurationScale(HookEntry entry) {
        try {
            Class<?> vaCls = Class.forName("android.animation.ValueAnimator");
            entry.hookAllMethods(vaCls, "setDuration", chain -> {
                if (!sEnabled) return chain.proceed();
                Object arg = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if (arg instanceof Long) {
                    long dur = (Long) arg;
                    if (dur > 0 && isQsOrShadeCaller()) {
                        return chain.proceed(new Object[]{
                                ShadeLagFixPolicy.scaledDuration(dur,
                                        ShadeLagFixPolicy.QS_ANIM_DURATION_SCALE)});
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked ValueAnimator#setDuration for QS animator scale");
        } catch (Throwable ignored) {
        }
    }

    private static boolean isQsOrShadeCaller() {
        // Direct callers are within the first frames; package segments are lowercase
        // by convention, so plain contains() avoids per-call String allocations.
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        int limit = Math.min(stack.length, 24);
        for (int i = 0; i < limit; i++) {
            String cn = stack[i].getClassName();
            if (cn.contains("quicksetting") || cn.contains(".shade.")
                    || cn.contains("NotificationPanel")) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ 3. Album-art color cache

    private static void hookMediaColorCache(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> extractorCls = cl.loadClass(CLS_MEDIA_COLOR_EXTRACTOR);
            Method extract = extractorCls.getDeclaredMethod("extractColorsFromDrawable", Drawable.class);
            extract.setAccessible(true);
            Class<?> resultType = extract.getReturnType();
            if (resultType.isPrimitive()) return;
            entry.hook(extract).intercept(chain -> {
                if (!sEnabled || chain.getArgs().isEmpty() || !(chain.getArg(0) instanceof BitmapDrawable)) {
                    return chain.proceed();
                }
                Bitmap bmp = ((BitmapDrawable) chain.getArg(0)).getBitmap();
                if (bmp == null || bmp.isRecycled()) return chain.proceed();

                int identity = System.identityHashCode(bmp);
                int gen = bmp.getGenerationId();
                synchronized (sColorCache) {
                    ColorEntry hit = sColorCache.get(identity);
                    if (hit != null && hit.bitmap.get() == bmp
                            && hit.generationId == gen && resultType.isInstance(hit.colors)) {
                        return hit.colors;
                    }
                }

                Object result = chain.proceed();
                if (result != null && resultType.isInstance(result)) {
                    synchronized (sColorCache) {
                        if (sColorCache.size() >= COLOR_CACHE_MAX) {
                            sColorCache.clear();
                        }
                        sColorCache.put(identity, new ColorEntry(bmp, gen, result));
                    }
                }
                return result;
            });
            Log.i(TAG, "Hooked MediaShaderColorExtractor#extractColorsFromDrawable");
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 4. QuickStar tile image cache

    private static void hookTileImageCache(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> vmCls = cl.loadClass(CLS_QS_SCENE_VIEW_MODEL);
            Method open = vmCls.getDeclaredMethod("openDrawableFromUri", Uri.class);
            open.setAccessible(true);
            if (!Drawable.class.isAssignableFrom(open.getReturnType())) return;
            entry.hook(open).intercept(chain -> {
                if (!sEnabled || chain.getArgs().isEmpty() || !(chain.getArg(0) instanceof Uri)) {
                    return chain.proceed();
                }
                Uri uri = (Uri) chain.getArg(0);
                Context ctx = sAppContext;
                if (ctx == null || !ShadeLagFixPolicy.isCacheableTileUri(uri.getScheme(), uri.getEncodedUserInfo())) {
                    return chain.proceed();
                }
                String key = uri.toString();
                String stamp = readFileStamp(ctx.getContentResolver(), uri);
                if (stamp == null) {
                    return chain.proceed();
                }
                synchronized (sTileImageCache) {
                    TileImageEntry cached = sTileImageCache.get(key);
                    if (cached != null && stamp.equals(cached.stamp) && !cached.bitmap.isRecycled()) {
                        return new BitmapDrawable(ctx.getResources(), cached.bitmap);
                    }
                }

                Object result = chain.proceed();
                if (result instanceof BitmapDrawable) {
                    Bitmap bmp = ((BitmapDrawable) result).getBitmap();
                    if (bmp != null && !bmp.isRecycled() && !bmp.isMutable()) {
                        int bytes = bmp.getAllocationByteCount();
                        if (bytes <= TILE_CACHE_MAX_BYTES / 2) {
                            synchronized (sTileImageCache) {
                                while (sTileCacheBytes + bytes > TILE_CACHE_MAX_BYTES && sTileImageCache.size() > 0) {
                                    Map<String, TileImageEntry> snap = sTileImageCache.snapshot();
                                    Iterator<String> it = snap.keySet().iterator();
                                    if (!it.hasNext()) break;
                                    String oldestKey = it.next();
                                    sTileImageCache.remove(oldestKey);
                                }
                                sTileImageCache.put(key, new TileImageEntry(stamp, bmp, bytes));
                                sTileCacheBytes += bytes;
                            }
                        }
                    }
                }
                return result;
            });
            Log.i(TAG, "Hooked QuickSettingSceneViewModel#openDrawableFromUri");
        } catch (Throwable ignored) {
        }
    }

    private static String readFileStamp(ContentResolver cr, Uri uri) {
        try (ParcelFileDescriptor pfd = cr.openFileDescriptor(uri, "r")) {
            if (pfd == null) return null;
            StructStat st = Os.fstat(pfd.getFileDescriptor());
            if (st == null || !OsConstants.S_ISREG(st.st_mode)) return null;
            return st.st_dev + ":" + st.st_ino + ":" + st.st_size + ":" + st.st_mtime;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
