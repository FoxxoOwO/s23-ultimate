package com.s23.enhancements;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.util.Log;
import android.view.View;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * Replaces the wallpaper background with solid black in Samsung One-handed mode
 * ({@code com.sec.android.easyonehand}) when enabled.
 */
public final class OneHandedModeHook {

    private static final String TAG = "S23Enhancer";

    public static final String TARGET_PACKAGE = "com.sec.android.easyonehand";
    public static final String PREF_BLACK_BG = PrefKeys.DISPLAY_ONEHAND_BLACK_BG;
    static final String BG_VIEW_CLASS = "com.sec.android.easyonehand.EOHBackgroundView";

    private static volatile boolean sInstalled;
    private static volatile boolean sLoggedOnce;

    private OneHandedModeHook() {
    }

    public static boolean isTargetPackage(String pkg) {
        return TARGET_PACKAGE.equals(pkg);
    }

    public static boolean shouldReplaceBackground(String viewClassName, boolean enabled) {
        return enabled && BG_VIEW_CLASS.equals(viewClassName);
    }

    private static boolean isOpaqueBlackColorDrawable(Object bg) {
        return bg instanceof ColorDrawable && ((ColorDrawable) bg).getColor() == Color.BLACK;
    }

    private static boolean isBlackBgEnabled(Context ctx, HookEntry entry) {
        try {
            if (ctx != null) {
                int v = Settings.Global.getInt(
                        ctx.getContentResolver(), SettingsMirror.PREFIX + PREF_BLACK_BG, -1);
                if (v >= 0) return v != 0;
            }
        } catch (Throwable ignored) {
        }
        return entry != null && entry.isPref(PREF_BLACK_BG, false);
    }

    @SuppressWarnings("deprecation")
    public static synchronized boolean install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null) return sInstalled;
        try {
            XposedInterface.Hooker bgInterceptor = chain -> {
                Object receiver = chain.getThisObject();
                if (receiver instanceof View) {
                    View view = (View) receiver;
                    if (shouldReplaceBackground(view.getClass().getName(),
                            isBlackBgEnabled(view.getContext(), entry))) {
                        Object[] args = chain.getArgs().toArray();
                        Object bg = args.length > 0 ? args[0] : null;
                        if (!isOpaqueBlackColorDrawable(bg)) {
                            if (!sLoggedOnce) {
                                sLoggedOnce = true;
                                Log.i(TAG, "Replaced One-handed mode background with black");
                            }
                            args[0] = new ColorDrawable(Color.BLACK);
                            return chain.proceed(args);
                        }
                    }
                }
                return chain.proceed();
            };

            Method setBgDrawable = View.class.getDeclaredMethod("setBackgroundDrawable", Drawable.class);
            entry.hook(setBgDrawable).intercept(bgInterceptor);
            Method setBg = View.class.getDeclaredMethod("setBackground", Drawable.class);
            entry.hook(setBg).intercept(bgInterceptor);

            if (cl != null) {
                try {
                    Class<?> bgViewCls = cl.loadClass(BG_VIEW_CLASS);
                    Method onAttached = bgViewCls.getDeclaredMethod("onAttachedToWindow");
                    entry.hook(onAttached).intercept(chain -> {
                        Object res = chain.proceed();
                        Object receiver = chain.getThisObject();
                        if (receiver instanceof View) {
                            View view = (View) receiver;
                            if (isBlackBgEnabled(view.getContext(), entry)
                                    && !isOpaqueBlackColorDrawable(view.getBackground())) {
                                view.setBackgroundColor(Color.BLACK);
                            }
                        }
                        return res;
                    });
                } catch (Throwable ignored) {
                }
            }

            sInstalled = true;
            Log.i(TAG, "Hooked View.setBackground/setBackgroundDrawable for One-handed mode");
            return true;
        } catch (Throwable t) {
            entry.reportIssue("onehand", "View.setBackground", t);
            return false;
        }
    }
}
