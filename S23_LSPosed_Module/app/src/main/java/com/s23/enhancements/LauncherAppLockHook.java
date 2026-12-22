package com.s23.enhancements;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Adds a lock/unlock toggle button in the top-left of Samsung Home's long-press popup
 * (opposite the App Info {@code i} button) whenever App Lock is enabled.
 */
public final class LauncherAppLockHook {

    private static final String TAG = "S23Enhancer";
    private static final String LAUNCHER_PKG = "com.sec.android.app.launcher";
    private static final String TAG_VIEW = "s23enh_launcher_applock";
    private static final Map<ViewGroup, int[]> ORIG_TITLE_PADDING =
            Collections.synchronizedMap(new WeakHashMap<>());

    private LauncherAppLockHook() {
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> view = cl.loadClass("com.honeyspace.ui.common.quickoption.GlobalOptionView");
            entry.hookAllMethods(view, "updateGlobalOptionLayoutSize", chain -> {
                Object result = chain.proceed();
                try {
                    updateTitleLockButton(chain.getThisObject());
                } catch (Throwable t) {
                    Log.w(TAG, "Launcher App Lock button failed: " + t);
                }
                return result;
            });
            Log.i(TAG, "Hooked launcher GlobalOptionView for App Lock toggle");
        } catch (Throwable t) {
            Log.w(TAG, "Launcher App Lock hook failed: " + t);
        }
    }

    private static void updateTitleLockButton(Object globalOptionView) throws Exception {
        Field containerField = HookEntry.findField(
                globalOptionView.getClass(), "globalOptionContainer");
        if (containerField == null) return;
        ViewGroup container = (ViewGroup) containerField.get(globalOptionView);
        if (container == null) return;

        Context ctx = container.getContext();
        View root = container.getRootView();
        if (ctx == null || root == null) return;

        int titleContainerId = ctx.getResources().getIdentifier(
                "quickoption_title_container", "id", LAUNCHER_PKG);
        if (titleContainerId == 0) return;
        View titleContainerRaw = root.findViewById(titleContainerId);
        if (!(titleContainerRaw instanceof ViewGroup)) return;
        ViewGroup titleContainer = (ViewGroup) titleContainerRaw;

        View existing = titleContainer.findViewWithTag(TAG_VIEW);
        if (!isAppLockEnabled(ctx)) {
            hideLockButton(titleContainer, existing);
            return;
        }

        int sideBtnId = ctx.getResources().getIdentifier(
                "quickoption_side_button", "id", LAUNCHER_PKG);
        View sideBtnRaw = sideBtnId != 0 ? root.findViewById(sideBtnId) : null;
        if (!(sideBtnRaw instanceof ImageView) || sideBtnRaw.getVisibility() != View.VISIBLE) {
            hideLockButton(titleContainer, existing);
            return;
        }
        ImageView sideBtn = (ImageView) sideBtnRaw;

        Field popupField = HookEntry.findField(globalOptionView.getClass(), "popup");
        Object popup = popupField != null ? popupField.get(globalOptionView) : null;

        String pkg = LauncherShareHook.resolvePackage(globalOptionView, popup, container, ctx);
        if (!AppLockPolicy.canLockPackage(pkg)) {
            hideLockButton(titleContainer, existing);
            return;
        }

        ImageView lockBtn;
        if (existing instanceof ImageView) {
            lockBtn = (ImageView) existing;
            balanceTitlePadding(titleContainer);
        } else {
            lockBtn = createLockButton(ctx, root, titleContainer, sideBtn);
        }
        lockBtn.setVisibility(View.VISIBLE);

        boolean locked = isPackageLocked(ctx, pkg);
        bindLockState(ctx, lockBtn, locked);

        final Object popupRef = popup;
        lockBtn.setOnClickListener(v -> {
            LauncherShareHook.dismissPopup(popupRef);
            if (isPackageLocked(ctx, pkg)) {
                launchUnlockToRemove(ctx, pkg);
            } else {
                addLockedPackage(ctx, pkg);
            }
        });
    }

    private static void hideLockButton(ViewGroup titleContainer, View existing) {
        if (existing != null) {
            existing.setVisibility(View.GONE);
        }
        int[] orig = ORIG_TITLE_PADDING.get(titleContainer);
        if (orig != null) {
            titleContainer.setPaddingRelative(
                    orig[0], orig[1], orig[2], orig[3]);
        }
    }

    private static void balanceTitlePadding(ViewGroup titleContainer) {
        if (!ORIG_TITLE_PADDING.containsKey(titleContainer)) {
            ORIG_TITLE_PADDING.put(titleContainer, new int[]{
                    titleContainer.getPaddingStart(),
                    titleContainer.getPaddingTop(),
                    titleContainer.getPaddingEnd(),
                    titleContainer.getPaddingBottom()
            });
        }
        int padEnd = ORIG_TITLE_PADDING.get(titleContainer)[2];
        titleContainer.setPaddingRelative(
                padEnd,
                titleContainer.getPaddingTop(),
                padEnd,
                titleContainer.getPaddingBottom());
    }

    private static ImageView createLockButton(Context ctx, View root,
            ViewGroup titleContainer, ImageView sideBtn) {
        ImageView lockBtn = new ImageView(ctx);
        lockBtn.setTag(TAG_VIEW);
        lockBtn.setFocusable(true);
        lockBtn.setClickable(true);
        lockBtn.setScaleType(sideBtn.getScaleType());
        lockBtn.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        lockBtn.setPaddingRelative(
                sideBtn.getPaddingStart(), sideBtn.getPaddingTop(),
                sideBtn.getPaddingEnd(), sideBtn.getPaddingBottom());

        Drawable sideBg = sideBtn.getBackground();
        if (sideBg != null && sideBg.getConstantState() != null) {
            lockBtn.setBackground(
                    sideBg.getConstantState().newDrawable(ctx.getResources(), ctx.getTheme()).mutate());
        } else if (sideBg != null) {
            lockBtn.setBackground(sideBg);
        }

        int width = sideBtn.getLayoutParams() != null && sideBtn.getLayoutParams().width > 0
                ? sideBtn.getLayoutParams().width
                : resolveDimenPx(ctx, "quick_option_title_app_info_container_width", 32);
        int height = sideBtn.getLayoutParams() != null && sideBtn.getLayoutParams().height > 0
                ? sideBtn.getLayoutParams().height
                : resolveDimenPx(ctx, "quick_option_title_app_info_container_height", 30);

        int sideMarginStart = 0;
        int sideMarginEnd = 0;
        if (sideBtn.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams sideLp =
                    (ViewGroup.MarginLayoutParams) sideBtn.getLayoutParams();
            sideMarginStart = sideLp.getMarginStart();
            sideMarginEnd = sideLp.getMarginEnd();
        }

        if (titleContainer instanceof LinearLayout) {
            // quickoption_title.xml uses asymmetric padding (36dp start, 5dp end) when there is
            // only a button on the end; balance it so the app title remains centered.
            balanceTitlePadding(titleContainer);

            int titleTextId = ctx.getResources().getIdentifier(
                    "quickoption_title_text", "id", LAUNCHER_PKG);
            View titleText = titleTextId != 0 ? root.findViewById(titleTextId) : null;
            if (titleText != null && titleText.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) titleText.getLayoutParams();
                if (tlp.width == ViewGroup.LayoutParams.MATCH_PARENT && tlp.weight == 0f) {
                    tlp.width = 0;
                    tlp.weight = 1f;
                    titleText.setLayoutParams(tlp);
                }
            }

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
            lp.gravity = Gravity.CENTER_VERTICAL;
            lp.setMarginStart(sideMarginEnd);
            lp.setMarginEnd(sideMarginStart);
            lockBtn.setLayoutParams(lp);
            titleContainer.addView(lockBtn, 0);
        } else {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    width, height, Gravity.START | Gravity.CENTER_VERTICAL);
            lp.setMarginStart(sideMarginEnd);
            lockBtn.setLayoutParams(lp);
            titleContainer.addView(lockBtn);
        }
        return lockBtn;
    }

    private static void bindLockState(Context ctx, ImageView lockBtn, boolean locked) {
        String primaryName = locked ? "quick_option_ic_app_lock" : "quick_option_ic_app_unlock";
        String fallbackName = locked ? "ic_lock" : "ic_unlock_lock_open";
        int resId = ctx.getResources().getIdentifier(primaryName, "drawable", LAUNCHER_PKG);
        if (resId == 0) {
            resId = ctx.getResources().getIdentifier(fallbackName, "drawable", LAUNCHER_PKG);
        }
        if (resId == 0) {
            resId = android.R.drawable.ic_lock_lock;
        }
        Drawable d = ctx.getDrawable(resId);
        if (d != null) {
            d = d.mutate();
            d.setTint(Color.WHITE);
            lockBtn.setImageDrawable(d);
        } else {
            lockBtn.setImageResource(resId);
        }
        lockBtn.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        boolean czech = HookEntry.isCzech(ctx);
        if (locked) {
            lockBtn.setContentDescription(czech ? "Odebrat ze zamčených aplikací" : "Remove from App Lock");
        } else {
            lockBtn.setContentDescription(czech ? "Přidat do zamčených aplikací" : "Add to App Lock");
        }
    }

    private static int resolveDimenPx(Context ctx, String name, int fallbackDp) {
        int id = ctx.getResources().getIdentifier(name, "dimen", LAUNCHER_PKG);
        if (id != 0) {
            return ctx.getResources().getDimensionPixelSize(id);
        }
        return Math.round(fallbackDp * ctx.getResources().getDisplayMetrics().density);
    }

    private static boolean isAppLockEnabled(Context ctx) {
        try {
            return Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_ENABLED, 0) != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isPackageLocked(Context ctx, String pkg) {
        try {
            String csv = Settings.Global.getString(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_PACKAGES);
            Set<String> locked = AppLockPolicy.parsePackages(csv);
            return locked.contains(pkg);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void addLockedPackage(Context ctx, String pkg) {
        Context rawApp = ctx.getApplicationContext();
        final Context appCtx = rawApp != null ? rawApp : ctx;
        Handler main = new Handler(Looper.getMainLooper());
        boolean czech = HookEntry.isCzech(appCtx);
        String okMsg = czech ? "Přidáno do zamčených aplikací" : "Added to App Lock";
        String failMsg = czech ? "Nepodařilo se zamknout aplikaci" : "Could not lock app";
        new Thread(() -> {
            boolean ok = false;
            try {
                Bundle extras = new Bundle();
                extras.putString(LocalSummaryProvider.ARG_PACKAGE, pkg);
                Bundle res = appCtx.getContentResolver().call(
                        LocalSummaryProvider.URI,
                        LocalSummaryProvider.METHOD_ADD_APPLOCK,
                        null,
                        extras);
                ok = res != null && res.getBoolean(LocalSummaryProvider.RES_OK, false);
            } catch (Throwable t) {
                Log.w(TAG, "Launcher add App Lock failed for " + pkg + ": " + t);
            }
            final boolean added = ok;
            main.post(() -> Toast.makeText(appCtx, added ? okMsg : failMsg, Toast.LENGTH_SHORT).show());
        }, "s23enh-applock-add").start();
    }

    private static void launchUnlockToRemove(Context ctx, String pkg) {
        // Remove mode needs a provider-minted single-use nonce; AppLockActivity refuses
        // to prompt without one. The provider call may start our process, so do it off
        // the popup's thread and launch from there.
        Context rawApp = ctx.getApplicationContext();
        final Context appCtx = rawApp != null ? rawApp : ctx;
        Handler main = new Handler(Looper.getMainLooper());
        String failMsg = HookEntry.isCzech(appCtx)
                ? "Nepodařilo se otevřít ověření zámku" : "Could not open lock verification";
        new Thread(() -> {
            String nonce = null;
            try {
                Bundle extras = new Bundle();
                extras.putString(LocalSummaryProvider.ARG_PACKAGE, pkg);
                Bundle res = appCtx.getContentResolver().call(
                        LocalSummaryProvider.URI,
                        LocalSummaryProvider.METHOD_REMOVE_APPLOCK_NONCE,
                        null,
                        extras);
                if (res != null && res.getBoolean(LocalSummaryProvider.RES_OK, false)) {
                    nonce = res.getString(LocalSummaryProvider.RES_NONCE);
                }
            } catch (Throwable t) {
                Log.w(TAG, "Launcher remove App Lock nonce failed for " + pkg + ": " + t);
            }
            if (nonce == null || nonce.isEmpty()) {
                Log.w(TAG, "Launcher remove App Lock: no nonce for " + pkg);
                main.post(() -> Toast.makeText(appCtx, failMsg, Toast.LENGTH_SHORT).show());
                return;
            }
            try {
                Intent intent = new Intent();
                intent.setClassName(AppLockPolicy.SELF_PACKAGE,
                        "com.s23.enhancements.ui.AppLockActivity");
                intent.putExtra(AppLockPolicy.EXTRA_TARGET_PACKAGE, pkg);
                intent.putExtra(AppLockPolicy.EXTRA_NONCE, nonce);
                intent.putExtra(AppLockPolicy.EXTRA_REMOVE_LOCK, true);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                appCtx.startActivity(intent);
            } catch (Throwable t) {
                Log.w(TAG, "Launcher remove App Lock failed for " + pkg + ": " + t);
                main.post(() -> Toast.makeText(appCtx, failMsg, Toast.LENGTH_SHORT).show());
            }
        }, "s23enh-applock-remove").start();
    }
}
