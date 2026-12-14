package com.s23.enhancements;

import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * {@code system_server} audio hooks:
 * 1. Bypasses Android/Samsung Safe Media Volume enforcement ({@link PrefKeys#SYSTEM_DISABLE_SAFE_VOLUME}).
 * 2. Applies custom media volume step granularity live ({@link PrefKeys#SYSTEM_VOLUME_STEPS}).
 */
final class AudioTweaksHook {

    private static final String TAG = "S23Enhancer";
    private static boolean sInstalled;
    private static boolean sObserverRegistered;
    private static WeakReference<Object> sAudioServiceRef = new WeakReference<>(null);

    private AudioTweaksHook() {
    }

    static synchronized void install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null || cl == null) return;
        sInstalled = true;

        hookSafeMediaVolume(entry, cl);
        hookVolumeSteps(entry, cl);
    }

    private static void hookSafeMediaVolume(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> sdh = cl.loadClass("com.android.server.audio.SoundDoseHelper");
            entry.hookAllMethods(sdh, "checkSafeMediaVolume", chain -> {
                if (entry.isPref(PrefKeys.SYSTEM_DISABLE_SAFE_VOLUME, false)) return Boolean.FALSE;
                return chain.proceed();
            });
            entry.hookAllMethods(sdh, "checkSafeMediaVolume_l", chain -> {
                if (entry.isPref(PrefKeys.SYSTEM_DISABLE_SAFE_VOLUME, false)) return Boolean.FALSE;
                return chain.proceed();
            });
            entry.hookAllMethods(sdh, "enforceSafeMediaVolume", chain -> {
                if (entry.isPref(PrefKeys.SYSTEM_DISABLE_SAFE_VOLUME, false)) return null;
                return chain.proceed();
            });
            entry.hookAllMethods(sdh, "enforceSafeMediaVolumeIfActive", chain -> {
                if (entry.isPref(PrefKeys.SYSTEM_DISABLE_SAFE_VOLUME, false)) return null;
                return chain.proceed();
            });
            Log.i(TAG, "Hooked SoundDoseHelper for Safe Media Volume bypass");
        } catch (Throwable t) {
            Log.w(TAG, "SoundDoseHelper hook skipped: " + t.getMessage());
        }

        try {
            Class<?> as = cl.loadClass("com.android.server.audio.AudioService");
            entry.hookAllMethods(as, "isSafeMediaVolumeStateActive", chain -> {
                if (entry.isPref(PrefKeys.SYSTEM_DISABLE_SAFE_VOLUME, false)) return Boolean.FALSE;
                return chain.proceed();
            });
        } catch (Throwable ignored) {
        }
    }

    private static void hookVolumeSteps(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> as = cl.loadClass("com.android.server.audio.AudioService");
            entry.hookAllMethods(as, "readPersistedSettings", chain -> {
                Object res = chain.proceed();
                Object service = chain.getThisObject();
                if (service != null) {
                    sAudioServiceRef = new WeakReference<>(service);
                    ensureVolumeObserver(entry, service);
                    int stepIndex = AudioTweaksPolicy.stepIndexForVolumeSteps(
                            entry.getIntPref(PrefKeys.SYSTEM_VOLUME_STEPS, 0));
                    if (stepIndex != AudioTweaksPolicy.DEFAULT_STEP_INDEX) {
                        applyToAudioService(service, stepIndex);
                    }
                }
                return res;
            });
            Log.i(TAG, "Hooked AudioService#readPersistedSettings for volume steps");
        } catch (Throwable t) {
            Log.w(TAG, "AudioService volume step hook skipped: " + t.getMessage());
        }
    }

    private static synchronized void ensureVolumeObserver(HookEntry entry, Object service) {
        if (sObserverRegistered) return;
        try {
            Field ctxField = HookEntry.findField(service.getClass(), "mContext");
            Object ctxObj = ctxField != null ? ctxField.get(service) : null;
            if (!(ctxObj instanceof Context)) return;
            Context ctx = (Context) ctxObj;
            Uri uri = Settings.Global.getUriFor(SettingsMirror.PREFIX + PrefKeys.SYSTEM_VOLUME_STEPS);
            ctx.getContentResolver().registerContentObserver(uri, false,
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override
                        public void onChange(boolean selfChange, Uri changedUri) {
                            Object target = sAudioServiceRef.get();
                            if (target == null) return;
                            int stepIndex = AudioTweaksPolicy.stepIndexForVolumeSteps(
                                    entry.getIntPref(PrefKeys.SYSTEM_VOLUME_STEPS, 0));
                            applyToAudioService(target, stepIndex);
                        }
                    });
            sObserverRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private static void applyToAudioService(Object service, int rawStep) {
        int stepIndex = AudioTweaksPolicy.stepIndexForVolumeSteps(rawStep);
        try {
            Method setCfg = service.getClass().getMethod("setAudioServiceConfig", String.class);
            long token = Binder.clearCallingIdentity();
            try {
                setCfg.invoke(service, AudioTweaksPolicy.audioServiceConfigParam(stepIndex));
            } finally {
                Binder.restoreCallingIdentity(token);
            }
            Log.i(TAG, "Applied media volume stepIndex=" + stepIndex);
            return;
        } catch (Throwable t) {
            Log.w(TAG, "setAudioServiceConfig failed, using field fallback: " + t.getMessage());
        }
        try {
            Field idxField = HookEntry.findField(service.getClass(), "mMediaVolumeStepIndex");
            if (idxField != null) idxField.setInt(service, stepIndex);
            Log.i(TAG, "Applied media volume steps fallback stepIndex=" + stepIndex);
        } catch (Throwable ignored) {
        }
    }
}
