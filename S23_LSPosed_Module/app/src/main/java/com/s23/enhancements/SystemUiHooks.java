package com.s23.enhancements;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import io.github.libxposed.api.XposedInterface;

/**
 * SystemUI hooks modeled after proven One UI 8.5 / 9 techniques:
 * - ExpandableNotificationRowController#setSystemExpanded + setChildrenExpanded for notifications
 * - ART deoptimize on NotificationIconContainer callers + Resources.getInteger for notif icon cap
 * - TextView attach + QSClockIndicatorView.notifyTimeChanged to attach onto the live status bar root
 * - ViewTreeObserver.OnPreDrawListener for live edge/item spacing, Wi-Fi/mobile icon merge, back button & pixel shift
 * - ViewGroup#dispatchTouchEvent (non-consuming) filtered to statusRoot + ComposeView battery discovery
 */
final class SystemUiHooks {

    private static final String TAG = "S23Enhancer";
    private static final String SYSUI_PKG = "com.android.systemui";
    private static final String GLOBAL_PREFIX = "s23enh_";
    private static final String CMD_RESTART_SYSUI = "s23enh_cmd_restart_systemui";

    // Power saving mode forces refresh_rate_mode=0. DisplayModeDirector re-reads these settings
    // live, so writing them back needs no restart.
    private static final String SETTING_LOW_POWER = "low_power";
    private static final String SECURE_REFRESH_RATE_MODE = "refresh_rate_mode";
    private static final String SETTING_PEAK_REFRESH_RATE = "peak_refresh_rate";
    /** Samsung keeps this on to cap the panel at 60 Hz while power saving runs. */
    private static final String SETTING_PMS_RATE_ENABLED = "pms_settings_refresh_rate_enabled";
    private static final String STATE_PSM_APPLIED = "s23enh_state_psm_rate";
    private static final String STATE_PSM_PREV_MODE = "s23enh_state_psm_prev_mode";
    private static final String STATE_PSM_PREV_PEAK = "s23enh_state_psm_prev_peak";
    private static final String STATE_PSM_PREV_PMS = "s23enh_state_psm_prev_pms";

    // Notification prefs
    private static final String PREF_NOTIF_AUTO_EXPAND = PrefKeys.NOTIF_AUTO_EXPAND;
    private static final String PREF_NOTIF_GROUPS_ONE_TAP = PrefKeys.NOTIF_EXPAND_GROUPS_ONE_TAP;
    private static final String PREF_NOTIF_KEEP_SILENT_SMALL = PrefKeys.NOTIF_KEEP_SILENT_SMALL;

    // Status bar layout & icon prefs
    private static final String PREF_SB_EDGE_MODE = PrefKeys.SB_EDGE_SPACE_MODE;
    private static final String PREF_SB_EDGE_DP = PrefKeys.SB_EDGE_SPACE_DP;
    private static final String PREF_SB_ITEM_SPACING = PrefKeys.SB_ITEM_SPACING;
    private static final String PREF_SB_MAX_NOTIF_ICONS = PrefKeys.SB_MAX_NOTIF_ICONS;
    private static final String PREF_SB_ONE_CONN_ICON = PrefKeys.SB_ONE_CONNECTION_ICON;
    private static final String PREF_SB_BACK_BUTTON = PrefKeys.SB_BACK_BUTTON;
    private static final String PREF_SB_HIDE_BATTERY_PCT = PrefKeys.SB_HIDE_BATTERY_PCT;
    private static final String PREF_SB_PILL_WIDTH = PrefKeys.SB_BATTERY_PILL_WIDTH;
    private static final String PREF_SB_BURN_IN = PrefKeys.SB_BURN_IN_PROTECT;
    private static final String PREF_SB_NET_SPEED = PrefKeys.SB_NET_SPEED;
    private static final String PREF_SB_NET_SPEED_MODE = PrefKeys.SB_NET_SPEED_MODE;
    private static final String PREF_SB_NET_SPEED_AUTO_HIDE = PrefKeys.SB_NET_SPEED_AUTO_HIDE;

    // Taps & feedback prefs
    private static final String PREF_SB_TAP_VIBRATE = PrefKeys.SB_TAP_VIBRATE;
    private static final String PREF_SB_TAP_VIBRATE_STRENGTH = PrefKeys.SB_TAP_VIBRATE_STRENGTH;
    private static final String PREF_SB_DOUBLE_TAP_SLEEP = PrefKeys.SB_DOUBLE_TAP_SLEEP;
    private static final String PREF_SB_TAP_PREFIX = PrefKeys.SB_TAP_PREFIX;
    private static final String PREF_SB_LONG_PREFIX = PrefKeys.SB_LONG_PREFIX;
    private static final String[] ACTION_TARGETS = {"battery", "clock", "camera_hole", "wifi", "mobile"};

    private static final String TAG_BACK_BTN = "s23_sb_back_btn";
    private static final String TAG_NET_SPEED = "s23_sb_net_speed";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile boolean sInstalled;
    private static boolean sInitDone;
    private static Context sAppCtx;
    private static HookEntry sModule;

    // Cached preferences refreshed via Settings.Global ContentObserver (avoids per-frame IPC)
    private static volatile boolean sCacheLoaded;
    private static volatile int sPrefEdgeMode = 0;
    private static volatile int sPrefEdgeDp = 4;
    private static volatile int sPrefItemSpacing = -1;
    private static volatile int sPrefMaxNotifIcons = 0;
    private static volatile boolean sPrefOneConn = false;
    private static volatile boolean sPrefBackBtn = false;
    private static volatile boolean sPrefBurnIn = true;
    private static volatile boolean sPrefNetSpeed = false;
    private static volatile int sPrefNetSpeedMode = 0;
    private static volatile boolean sPrefNetSpeedAutoHide = true;
    private static volatile boolean sPrefTapVibrate = true;
    private static volatile int sPrefTapVibrateStrength = 1;
    private static volatile boolean sPrefDoubleTapSleep = false;
    private static volatile boolean sPrefHideBatteryPct = false;
    private static volatile int sPrefPillWidth = -1;
    private static volatile boolean sPrefNotifAutoExpand = false;
    private static volatile boolean sPrefNotifGroupsOneTap = false;
    private static volatile boolean sPrefNotifKeepSilentSmall = true;
    private static volatile int sPrefPsmRate = 0;
    private static Field fPillText;
    private static Field fPillWidth;
    private static Field fPillIcon;
    private static Field fPillHeight;
    // Original width per layout state, so repeated measures never shrink twice
    private static final java.util.WeakHashMap<Object, Integer> sPillOriginalWidth = new java.util.WeakHashMap<>();
    private static final ConcurrentHashMap<String, String> sPrefActions = new ConcurrentHashMap<>();

    // Cached status bar child views
    private static WeakReference<View> sSystemIconsRef = new WeakReference<>(null);
    private static WeakReference<View> sRightClockRef = new WeakReference<>(null);
    private static WeakReference<View> sWifiRef = new WeakReference<>(null);
    private static WeakReference<View> sNotifIconsRef = new WeakReference<>(null);

    // Resource IDs resolved once from com.android.systemui
    private static int sClockId;
    private static int sBatteryId;
    private static int sBatteryComposableId;
    private static int sSystemIconsId;
    private static int sStatusContentsId;
    private static int sRightClockContainerId;
    private static int sWifiSignalId;
    private static int sMobileSignalId;
    private static int sStatusIconsId;
    private static int sNotifIconsId;
    private static int sIdMaxNotifStatic = -2;

    // Live status bar views
    private static volatile WeakReference<View> sStatusRoot = new WeakReference<>(null);
    private static WeakReference<TextView> sClockRef = new WeakReference<>(null);
    private static final List<WeakReference<TextView>> sClockCandidates = new ArrayList<>();
    private static long sLastClockCheck;
    private static WeakReference<TextView> sBackBtn = new WeakReference<>(null);
    private static WeakReference<TextView> sNetSpeedView = new WeakReference<>(null);
    private static int sNetSpeedLastMode = -1;
    private static Runnable sNetSpeedTick;
    private static boolean sNetSpeedRunning;
    private static long sLastNetRx = -1L;
    private static long sLastNetTx = -1L;
    private static long sLastNetTimeMs;
    private static ViewTreeObserver sObserver;
    private static ViewTreeObserver.OnPreDrawListener sPreDraw;

    // Edge & item spacing originals
    private static WeakReference<View> sPadView = new WeakReference<>(null);
    private static int[] sOrigPad;
    private static final WeakHashMap<View, int[]> sOrigItemGap = new WeakHashMap<>();

    // One connection icon merge state
    private static WeakReference<View> sMobileBox = new WeakReference<>(null);
    private static boolean sMergeApplied;
    private static volatile boolean sMergeHide;
    private static Class<?> sMobileCls;
    private static boolean sMergeHooked;
    private static boolean sMergeHookFailed;

    // Burn-in pixel-shift state
    private static final int[][] SHIFT = {
            {0, 0}, {2, 0}, {3, 1}, {1, 1}, {-1, 1}, {-3, 0},
            {-2, -1}, {0, -1}, {2, -1}, {1, 0}, {-1, 0}, {-2, 1}
    };
    private static int sShiftStep;
    private static WeakReference<View> sShiftedRef = new WeakReference<>(null);
    private static int[] sCurShift = {0, 0};
    private static float sLastShiftX;
    private static float sLastShiftY;
    private static Runnable sShiftTick;

    // Touch state
    private static float sDownX;
    private static float sDownY;
    private static boolean sMoved;
    private static boolean sLongFired;
    private static boolean sTouchBack;
    private static boolean sTouchBg;
    private static String sDownTarget = "empty";
    private static Runnable sLongPressTask;
    private static long sLastBgTapMs;
    private static float sLastBgX;
    private static final int[] sLoc = new int[2];

    // Notification reflection cache
    private static Field fCtrlView, fSysExpanded, fUserChanged, fIsBundle, fIsSummary, fChildrenCont, fAttachedChildren, fEntryAdapter;
    private static Method mRowIsChildInGroup, mRowIsGroupExpanded, mRowIsExpanded, mRowNotifyHeight, mRowOnExpansionChanged;
    private static Method mAdapterImportance, mAdapterAmbient;
    private static Field fNicMaxIcons;

    private SystemUiHooks() {
    }

    static synchronized void install(HookEntry module, ClassLoader cl) {
        if (sInstalled) return;
        sInstalled = true;
        sModule = module;

        hookBatteryController(module, cl);
        hookBatteryPercent(module, cl);
        hookNotifications(module, cl);
        hookMaxNotificationIcons(module, cl);
        hookItemSpacing(module, cl);
        hookBurnInProtection(module, cl);
        hookClockAndStatusBar(module, cl);
        hookTouchRouter(module, cl);
    }

    // ------------------------------------------------------------------ 1. BatteryController

    private static void hookBatteryController(HookEntry module, ClassLoader cl) {
        try {
            Class<?> cls = cl.loadClass("com.android.systemui.statusbar.policy.BatteryControllerImpl");
            module.hookAllMethods(cls, "updatePowerSave", chain -> {
                Object res = chain.proceed();
                StatusBarActions.sBatteryController = chain.getThisObject();
                return res;
            });
            Log.i(TAG, "Hooked BatteryControllerImpl#updatePowerSave");
        } catch (Throwable t) {
            module.reportIssue("systemui", "BatteryControllerImpl", t);
        }
    }

    // ------------------------------------------------------------------ 2. Battery percentage hide

    private static void hookBatteryPercent(HookEntry module, ClassLoader cl) {
        // Compose battery pill: blank the level text so the pill keeps its icon but loses the number
        try {
            Class<?> lambda = cl.loadClass("com.android.systemui.battery.view.SamsungBatteryComposeViewKt$$ExternalSyntheticLambda0");
            Method invoke = lambda.getDeclaredMethod("invoke", Object.class);
            module.hook(invoke).intercept(chain -> {
                if (sPrefHideBatteryPct) {
                    try {
                        if (fPillText == null) {
                            Field f = lambda.getDeclaredField("f$3");
                            f.setAccessible(true);
                            fPillText = f;
                        }
                        fPillText.set(chain.getThisObject(), "");
                    } catch (Throwable ignored) {}
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked SamsungBatteryComposeView lambda (pct text blank)");
        } catch (Throwable t) {
            module.reportIssue("systemui", "SamsungBatteryComposeView lambda", t);
        }

        // Narrow the pill by the share (%) of the number's reserved width, 0 = Samsung default.
        // Applied in the measure policy so a pref change only needs requestLayout(), not a restart.
        try {
            Class<?> policyCls = cl.loadClass("com.android.systemui.battery.SamsungBatteryMeasurePolicy");
            Field stateField = policyCls.getDeclaredField("state");
            stateField.setAccessible(true);
            module.hookAllMethods(policyCls, "measure-3p2s80s", chain -> {
                try {
                    Object policy = chain.getThisObject();
                    Object state = stateField.get(policy);
                    if (state != null) applyPillWidth(state);
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked SamsungBatteryMeasurePolicy#measure (pill width)");
        } catch (Throwable t) {
            module.reportIssue("systemui", "SamsungBatteryMeasurePolicy", t);
        }

        // Hook BatteryMeterView#updateShowPercent → also hide the external percent TextView
        try {
            Class<?> cls = cl.loadClass("com.android.systemui.battery.BatteryMeterView");
            module.hookAllMethods(cls, "updateShowPercent", chain -> {
                chain.proceed();
                if (sPrefHideBatteryPct) {
                    try {
                        Field f = cls.getDeclaredField("mBatteryPercentView");
                        f.setAccessible(true);
                        View v = (View) f.get(chain.getThisObject());
                        if (v != null) v.setVisibility(View.GONE);
                    } catch (Throwable ignored) {}
                }
                return null;
            });
            Log.i(TAG, "Hooked BatteryMeterView#updateShowPercent");
        } catch (Throwable t) {
            module.reportIssue("systemui", "BatteryMeterView pct", t);
        }
    }

    // ------------------------------------------------------------------ 3. Notifications

    private static void hookNotifications(HookEntry module, ClassLoader cl) {
        try {
            Class<?> rowCls = cl.loadClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow");
            Class<?> ctrlCls = cl.loadClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRowController");
            Class<?> contCls = cl.loadClass("com.android.systemui.statusbar.notification.stack.NotificationChildrenContainer");

            fCtrlView = findField(ctrlCls, "mView");
            fSysExpanded = findField(rowCls, "mIsSystemExpanded");
            fUserChanged = findField(rowCls, "mHasUserChangedExpansion");
            fIsBundle = findField(rowCls, "mIsBundle");
            fIsSummary = findField(rowCls, "mIsSummaryWithChildren");
            fChildrenCont = findField(rowCls, "mChildrenContainer");
            fEntryAdapter = findField(rowCls, "mEntryAdapter");
            fAttachedChildren = findField(contCls, "mAttachedChildren");

            mRowIsChildInGroup = findMethod(rowCls, "isChildInGroup");
            mRowIsGroupExpanded = findMethod(rowCls, "isGroupExpanded");
            mRowIsExpanded = findMethod(rowCls, "isExpanded", boolean.class);
            mRowNotifyHeight = findMethod(rowCls, "notifyHeightChanged", String.class, boolean.class);
            mRowOnExpansionChanged = findMethod(rowCls, "onExpansionChanged", boolean.class, boolean.class);

            try {
                Class<?> eaCls = cl.loadClass("com.android.systemui.statusbar.notification.collection.EntryAdapter");
                mAdapterImportance = findMethod(eaCls, "getImportance");
                mAdapterAmbient = findMethod(eaCls, "isAmbient");
            } catch (Throwable t) {
                Log.w(TAG, "EntryAdapter silent check unavailable: " + t.getMessage());
            }

            Method setSys = ctrlCls.getDeclaredMethod("setSystemExpanded", boolean.class);
            module.hook(setSys).intercept(chain -> {
                ensureCache(module);
                boolean openAll = sPrefNotifAutoExpand;
                boolean groupOpen = sPrefNotifGroupsOneTap;
                if (!openAll && !groupOpen) {
                    return chain.proceed();
                }
                try {
                    Object row = fCtrlView != null ? fCtrlView.get(chain.getThisObject()) : null;
                    if (row != null && !fIsBundle.getBoolean(row) && !fIsSummary.getBoolean(row)) {
                        boolean isChild = Boolean.TRUE.equals(mRowIsChildInGroup.invoke(row));
                        if (isChild) {
                            if (groupOpen && Boolean.TRUE.equals(mRowIsGroupExpanded.invoke(row))) {
                                if (!(sPrefNotifKeepSilentSmall && isSilentRow(row))) {
                                    Object[] args = chain.getArgs().toArray();
                                    args[0] = Boolean.TRUE;
                                    return chain.proceed(args);
                                }
                            }
                        } else if (openAll) {
                            if (!(sPrefNotifKeepSilentSmall && isSilentRow(row))) {
                                Object[] args = chain.getArgs().toArray();
                                args[0] = Boolean.TRUE;
                                return chain.proceed(args);
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "setSystemExpanded hook error: " + t.getMessage());
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked ExpandableNotificationRowController#setSystemExpanded");

            Method setKids = rowCls.getDeclaredMethod("setChildrenExpanded", boolean.class);
            module.hook(setKids).intercept(chain -> {
                Object res = chain.proceed();
                ensureCache(module);
                if (!sPrefNotifGroupsOneTap) return res;
                try {
                    Object summary = chain.getThisObject();
                    boolean open = !chain.getArgs().isEmpty() && Boolean.TRUE.equals(chain.getArg(0));
                    if (summary != null && fIsSummary.getBoolean(summary) && !fIsBundle.getBoolean(summary)) {
                        Object cont = fChildrenCont.get(summary);
                        if (cont != null) {
                            List<?> kids = (List<?>) fAttachedChildren.get(cont);
                            if (kids != null) {
                                boolean keepSilent = sPrefNotifKeepSilentSmall;
                                for (int i = 0; i < kids.size(); i++) {
                                    Object k = kids.get(i);
                                    if (k == null) continue;
                                    if (fUserChanged.getBoolean(k) || fSysExpanded.getBoolean(k) == open) continue;
                                    if (open && keepSilent && isSilentRow(k)) continue;
                                    boolean was = Boolean.TRUE.equals(mRowIsExpanded.invoke(k, false));
                                    fSysExpanded.setBoolean(k, open);
                                    mRowNotifyHeight.invoke(k, "S23Enhancer", false);
                                    mRowOnExpansionChanged.invoke(k, false, was);
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "setChildrenExpanded hook error: " + t.getMessage());
                }
                return res;
            });
            Log.i(TAG, "Hooked ExpandableNotificationRow#setChildrenExpanded");
        } catch (Throwable t) {
            module.reportIssue("systemui", "notifications", t);
        }
    }

    private static boolean isSilentRow(Object row) {
        if (row == null || fEntryAdapter == null) return false;
        try {
            Object ea = fEntryAdapter.get(row);
            if (ea == null) return false;
            if (mAdapterAmbient != null && Boolean.TRUE.equals(mAdapterAmbient.invoke(ea))) return true;
            if (mAdapterImportance != null) {
                Object imp = mAdapterImportance.invoke(ea);
                if (imp instanceof Integer && (Integer) imp < 3) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    // ------------------------------------------------------------------ 3. Notification Icon Cap

    private static void hookMaxNotificationIcons(HookEntry module, ClassLoader cl) {
        try {
            Method getInt = Resources.class.getDeclaredMethod("getInteger", int.class);
            module.hook(getInt).intercept(chain -> {
                Object res = chain.proceed();
                try {
                    int want = maxNotifIcons(module);
                    if (want <= 0) return res;
                    Resources r = (Resources) chain.getThisObject();
                    if (sIdMaxNotifStatic == -2) {
                        sIdMaxNotifStatic = r.getIdentifier("max_notif_static_icons", "integer", SYSUI_PKG);
                    }
                    int id = (Integer) chain.getArg(0);
                    if (id != 0 && id == sIdMaxNotifStatic) {
                        return want;
                    }
                } catch (Throwable ignored) {
                }
                return res;
            });
            Log.i(TAG, "Hooked Resources#getInteger for max_notif_static_icons");
        } catch (Throwable t) {
            module.reportIssue("systemui", "Resources#getInteger", t);
        }

        try {
            Class<?> nicCls = cl.loadClass("com.android.systemui.statusbar.phone.NotificationIconContainer");
            fNicMaxIcons = findField(nicCls, "mMaxIcons");
            for (Method m : nicCls.getDeclaredMethods()) {
                if ("calculateIconXTranslations".equals(m.getName())
                        || "applyIconStates".equals(m.getName())
                        || "onMeasure".equals(m.getName())) {
                    try {
                        module.deoptimize(m);
                        Log.i(TAG, "Deoptimized NotificationIconContainer#" + m.getName());
                    } catch (Throwable t) {
                        Log.w(TAG, "deoptimize failed for " + m.getName() + ": " + t.getMessage());
                    }
                }
            }
            for (String mName : new String[]{"onMeasure", "calculateIconXTranslations", "initResources"}) {
                module.hookAllMethods(nicCls, mName, chain -> {
                    applyMaxIconsToContainer(module, chain.getThisObject());
                    return chain.proceed();
                });
            }
            module.hookAllMethods(nicCls, "shouldForceOverflow", chain -> {
                int want = maxNotifIcons(module);
                if (want <= 0) return chain.proceed();
                Object[] args = chain.getArgs().toArray();
                if (args.length > 0 && args[args.length - 1] instanceof Integer) {
                    args[args.length - 1] = want;
                    return chain.proceed(args);
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked NotificationIconContainer#shouldForceOverflow + mMaxIcons");
        } catch (Throwable t) {
            module.reportIssue("systemui", "NotificationIconContainer", t);
        }

        try {
            Class<?> vmCls = cl.loadClass(
                    "com.android.systemui.statusbar.notification.icon.ui.viewmodel.NotificationIconContainerStatusBarViewModel");
            module.hookConstructors(vmCls, chain -> {
                Object res = chain.proceed();
                if (maxNotifIcons(module) > 0) {
                    setFieldInt(chain.getThisObject(), "maxIcons", Integer.MAX_VALUE);
                }
                return res;
            });
            Log.i(TAG, "Hooked NotificationIconContainerStatusBarViewModel");
        } catch (Throwable t) {
            Log.w(TAG, "NotificationIconContainerStatusBarViewModel hook failed: " + t.getMessage());
        }
    }

    // ------------------------------------------------------------------ 4. Item Spacing & Burn-in

    private static void hookItemSpacing(HookEntry module, ClassLoader cl) {
        try {
            Class<?> sicCls = cl.loadClass("com.android.systemui.statusbar.phone.StatusIconContainer");
            for (Method m : sicCls.getDeclaredMethods()) {
                if (m.getName().startsWith("reloadDimens") || "onAttachedToWindow".equals(m.getName())) {
                    try {
                        module.hook(m).intercept(chain -> {
                            Object res = chain.proceed();
                            if (chain.getThisObject() instanceof View) {
                                int dp = itemSpacingDp(module);
                                if (dp >= 0) {
                                    float d = ((View) chain.getThisObject()).getResources().getDisplayMetrics().density;
                                    setFieldInt(chain.getThisObject(), "mIconSpacing", Math.round(dp * d));
                                }
                            }
                            return res;
                        });
                    } catch (Throwable ignored) {
                    }
                }
            }
            Log.i(TAG, "Hooked StatusIconContainer");
        } catch (Throwable t) {
            module.reportIssue("systemui", "StatusIconContainer", t);
        }
    }

    private static void hookBurnInProtection(HookEntry module, ClassLoader cl) {
        try {
            Class<?> cls = cl.loadClass("com.android.systemui.statusbar.phone.IndicatorMarqueeGardener");
            module.hookAllMethods(cls, "updateMarqueeValues", chain -> {
                if (!burnInEnabled(module)) return null;
                return chain.proceed();
            });
            Log.i(TAG, "Hooked IndicatorMarqueeGardener");
        } catch (Throwable t) {
            Log.w(TAG, "IndicatorMarqueeGardener hook failed: " + t.getMessage());
        }
    }

    // ------------------------------------------------------------------ 5. Clock, Root & Live Sync

    private static void hookClockAndStatusBar(HookEntry module, ClassLoader cl) {
        try {
            Method attach = TextView.class.getDeclaredMethod("onAttachedToWindow");
            module.hook(attach).intercept(chain -> {
                Object res = chain.proceed();
                if (chain.getThisObject() instanceof TextView) {
                    onTextViewAttached((TextView) chain.getThisObject());
                }
                return res;
            });
            Log.i(TAG, "Hooked TextView#onAttachedToWindow");
        } catch (Throwable t) {
            module.reportIssue("systemui", "TextView#onAttachedToWindow", t);
        }

        try {
            Class<?> clockCls = cl.loadClass("com.android.systemui.statusbar.policy.QSClockIndicatorView");
            Class<?> bellCls = cl.loadClass("com.android.systemui.statusbar.policy.QSClockBellSound");
            Method notify = clockCls.getDeclaredMethod("notifyTimeChanged", bellCls);
            module.hook(notify).intercept(chain -> {
                Object res = chain.proceed();
                if (chain.getThisObject() instanceof TextView) {
                    considerClock((TextView) chain.getThisObject());
                }
                return res;
            });
            Log.i(TAG, "Hooked QSClockIndicatorView#notifyTimeChanged");
        } catch (Throwable t) {
            Log.w(TAG, "QSClockIndicatorView#notifyTimeChanged hook failed: " + t.getMessage());
        }
    }

    private static synchronized void initOnce(Context anyCtx) {
        if (sInitDone || anyCtx == null) return;
        sInitDone = true;
        sAppCtx = anyCtx.getApplicationContext() != null ? anyCtx.getApplicationContext() : anyCtx;
        if (sModule != null) {
            sModule.setAppContext(sAppCtx);
        }
        Resources res = sAppCtx.getResources();
        sClockId = res.getIdentifier("clock", "id", SYSUI_PKG);
        sBatteryId = res.getIdentifier("battery", "id", SYSUI_PKG);
        sBatteryComposableId = res.getIdentifier("battery_meter_composable_view", "id", SYSUI_PKG);
        sSystemIconsId = res.getIdentifier("system_icons", "id", SYSUI_PKG);
        sStatusContentsId = res.getIdentifier("status_bar_contents", "id", SYSUI_PKG);
        sRightClockContainerId = res.getIdentifier("right_clock_container", "id", SYSUI_PKG);
        sWifiSignalId = res.getIdentifier("wifi_signal", "id", SYSUI_PKG);
        sMobileSignalId = res.getIdentifier("mobile_signal", "id", SYSUI_PKG);
        sStatusIconsId = res.getIdentifier("statusIcons", "id", SYSUI_PKG);
        sNotifIconsId = res.getIdentifier("notificationIcons", "id", SYSUI_PKG);

        refreshPrefCache(sModule);
        applyPsmRefreshRate(sAppCtx);
        // Lets the companion app tell whether this process was started by the current module build.
        try {
            Settings.Global.putLong(sAppCtx.getContentResolver(), GLOBAL_PREFIX + "sysui_started_at",
                    System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
        registerRestartTriggers(sAppCtx);
        startShiftLoop();
        Log.i(TAG, "SystemUiHooks initialized: clockId=" + sClockId
                + " systemIconsId=" + sSystemIconsId + " contentsId=" + sStatusContentsId
                + " notifIconsId=" + sNotifIconsId + " batCompId=" + sBatteryComposableId
                + " maxNotif=" + sPrefMaxNotifIcons
                + " tapBattery=" + actionPref(PREF_SB_TAP_PREFIX, "battery"));
    }

    private static void ensureCache(HookEntry mod) {
        if (!sCacheLoaded && mod != null) {
            refreshPrefCache(mod);
        }
    }

    private static synchronized void refreshPrefCache(HookEntry mod) {
        if (mod == null) return;
        sPrefEdgeMode = mod.getIntPref(PREF_SB_EDGE_MODE, 0);
        sPrefEdgeDp = mod.getIntPref(PREF_SB_EDGE_DP, 4);
        sPrefItemSpacing = mod.getIntPref(PREF_SB_ITEM_SPACING, -1);
        sPrefMaxNotifIcons = mod.getIntPref(PREF_SB_MAX_NOTIF_ICONS, 0);
        sPrefOneConn = mod.isPref(PREF_SB_ONE_CONN_ICON, false);
        sPrefBackBtn = mod.isPref(PREF_SB_BACK_BUTTON, false);
        sPrefBurnIn = mod.isPref(PREF_SB_BURN_IN, true);
        sPrefNetSpeed = mod.isPref(PREF_SB_NET_SPEED, false);
        sPrefNetSpeedMode = mod.getIntPref(PREF_SB_NET_SPEED_MODE, 0);
        sPrefNetSpeedAutoHide = mod.isPref(PREF_SB_NET_SPEED_AUTO_HIDE, true);
        sPrefTapVibrate = mod.isPref(PREF_SB_TAP_VIBRATE, true);
        sPrefTapVibrateStrength = mod.getIntPref(PREF_SB_TAP_VIBRATE_STRENGTH, 1);
        sPrefDoubleTapSleep = mod.isPref(PREF_SB_DOUBLE_TAP_SLEEP, false);
        sPrefHideBatteryPct = mod.isPref(PREF_SB_HIDE_BATTERY_PCT, false);
        sPrefPillWidth = mod.getIntPref(PREF_SB_PILL_WIDTH, -1);
        sPrefNotifAutoExpand = mod.isPref(PREF_NOTIF_AUTO_EXPAND, false);
        sPrefNotifGroupsOneTap = mod.isPref(PREF_NOTIF_GROUPS_ONE_TAP, false);
        sPrefNotifKeepSilentSmall = mod.isPref(PREF_NOTIF_KEEP_SILENT_SMALL, true);
        sPrefPsmRate = mod.getIntPref(PrefKeys.BATTERY_PSM_REFRESH_RATE, 0);
        for (String target : ACTION_TARGETS) {
            String tapKey = PREF_SB_TAP_PREFIX + target;
            String longKey = PREF_SB_LONG_PREFIX + target;
            sPrefActions.put(tapKey, mod.getStringPref(tapKey, StatusBarActions.ACTION_NONE));
            sPrefActions.put(longKey, mod.getStringPref(longKey, StatusBarActions.ACTION_NONE));
        }
        sCacheLoaded = true;
    }

    private static int maxNotifIcons(HookEntry mod) {
        ensureCache(mod);
        return sPrefMaxNotifIcons;
    }

    private static int itemSpacingDp(HookEntry mod) {
        ensureCache(mod);
        return sPrefItemSpacing;
    }

    private static boolean burnInEnabled(HookEntry mod) {
        ensureCache(mod);
        return sPrefBurnIn;
    }

    private static String actionPref(String prefix, String target) {
        String val = sPrefActions.get(prefix + target);
        return val != null ? val : StatusBarActions.ACTION_NONE;
    }

    private static void addClockCandidate(TextView tv) {
        boolean already = false;
        for (int i = sClockCandidates.size() - 1; i >= 0; i--) {
            TextView existing = sClockCandidates.get(i).get();
            if (existing == null) {
                sClockCandidates.remove(i);
            } else if (existing == tv) {
                already = true;
            }
        }
        if (!already) {
            sClockCandidates.add(new WeakReference<>(tv));
        }
    }

    private static void onTextViewAttached(TextView tv) {
        if (tv == null) return;
        if (!sInitDone) initOnce(tv.getContext());
        if (sClockId == 0 || tv.getId() != sClockId) return;
        if (TAG_BACK_BTN.equals(tv.getTag()) || TAG_NET_SPEED.equals(tv.getTag())) return;
        if (!tv.getClass().getName().contains("Clock")) return;
        if (!(tv.getParent() instanceof LinearLayout)) return;
        addClockCandidate(tv);
        TextView cur = sClockRef.get();
        if (cur == null || !cur.isAttachedToWindow() || !cur.isShown()) {
            attachToClock(tv);
        }
    }

    private static void considerClock(TextView tv) {
        if (tv == null) return;
        if (!sInitDone) initOnce(tv.getContext());
        if (sClockId == 0 || tv.getId() != sClockId) return;
        if (TAG_BACK_BTN.equals(tv.getTag()) || TAG_NET_SPEED.equals(tv.getTag())) return;
        if (!tv.isShown() || !(tv.getParent() instanceof LinearLayout)) return;

        TextView cur = sClockRef.get();
        View statusRoot = sStatusRoot.get();
        if (cur == tv && statusRoot == tv.getRootView() && sObserver != null && sObserver.isAlive()) {
            return;
        }
        if (cur != null && cur.isShown() && statusRoot == cur.getRootView()) {
            return;
        }
        addClockCandidate(tv);
        attachToClock(tv);
    }

    private static void attachToClock(TextView clock) {
        detachClockObserver();
        sClockRef = new WeakReference<>(clock);
        View root = clock.getRootView();
        sStatusRoot = new WeakReference<>(root);

        sPreDraw = () -> {
            syncStatusBar();
            return true;
        };
        sObserver = clock.getViewTreeObserver();
        if (sObserver != null && sObserver.isAlive()) {
            sObserver.addOnPreDrawListener(sPreDraw);
        }
        syncStatusBar();
        View bat = findBattery(root);
        Log.i(TAG, "Attached to status bar clock: " + clock.getClass().getName()
                + " root=" + (root != null ? root.getClass().getSimpleName() : "null")
                + " battery=" + (bat != null ? bat.getClass().getSimpleName() : "null"));
    }

    private static void detachClockObserver() {
        try {
            if (sObserver != null && sObserver.isAlive() && sPreDraw != null) {
                sObserver.removeOnPreDrawListener(sPreDraw);
            }
        } catch (Throwable ignored) {
        }
        sObserver = null;
        sPreDraw = null;
    }

    private static void syncStatusBar() {
        View root = sStatusRoot.get();
        TextView clock = sClockRef.get();
        HookEntry mod = sModule;
        if (root == null || clock == null || mod == null) return;

        if (!clock.isShown()) {
            long now = SystemClock.uptimeMillis();
            if (now - sLastClockCheck >= 500L) {
                sLastClockCheck = now;
                for (int i = sClockCandidates.size() - 1; i >= 0; i--) {
                    TextView c = sClockCandidates.get(i).get();
                    if (c == null) {
                        sClockCandidates.remove(i);
                    } else if (c != clock && c.isShown() && c.getParent() instanceof LinearLayout) {
                        final TextView nextClock = c;
                        MAIN.post(() -> attachToClock(nextClock));
                        return;
                    }
                }
            }
        }

        applyEdgeSpacing(root);
        applyClockRowGap(root);
        applyOneConnectionIcon(mod, root);
        syncNotifIconsMax(root);
        syncBackButton(clock);
        syncNetSpeed(root, clock);
    }

    private static void applyMaxIconsToContainer(HookEntry module, Object container) {
        if (!(container instanceof View) || fNicMaxIcons == null) return;
        View v = (View) container;
        int nicId = sNotifIconsId;
        if (nicId == 0) {
            nicId = v.getResources().getIdentifier("notificationIcons", "id", SYSUI_PKG);
            if (nicId != 0) sNotifIconsId = nicId;
        }
        if (nicId == 0 || v.getId() != nicId) return;
        int want = maxNotifIcons(module);
        if (want <= 0) return;
        try {
            if (fNicMaxIcons.getInt(v) != want) {
                fNicMaxIcons.setInt(v, want);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void syncNotifIconsMax(View root) {
        if (sNotifIconsId == 0 || fNicMaxIcons == null) return;
        int want = sPrefMaxNotifIcons;
        if (want <= 0) return;
        View nic = sNotifIconsRef.get();
        if (nic == null || !nic.isAttachedToWindow() || nic.getRootView() != root) {
            nic = root.findViewById(sNotifIconsId);
            sNotifIconsRef = new WeakReference<>(nic);
        }
        if (nic == null) return;
        try {
            if (fNicMaxIcons.getInt(nic) != want) {
                fNicMaxIcons.setInt(nic, want);
                nic.requestLayout();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void applyEdgeSpacing(View root) {
        if (sStatusContentsId == 0) return;
        View v = sPadView.get();
        if (v == null || !v.isAttachedToWindow() || v.getRootView() != root) {
            v = root.findViewById(sStatusContentsId);
            sPadView = new WeakReference<>(v);
            sOrigPad = null;
        }
        if (v == null) return;

        int mode = sPrefEdgeMode;
        if (mode != 0) {
            int dp = (mode == 1) ? 4 : Math.max(0, Math.min(32, sPrefEdgeDp));
            if (sOrigPad == null) {
                sOrigPad = new int[]{v.getPaddingLeft(), v.getPaddingRight()};
            }
            int px = Math.round(dp * v.getResources().getDisplayMetrics().density);
            if (v.getPaddingLeft() != px || v.getPaddingRight() != px) {
                v.setPadding(px, v.getPaddingTop(), px, v.getPaddingBottom());
            }
        } else if (sOrigPad != null) {
            if (v.getPaddingLeft() != sOrigPad[0] || v.getPaddingRight() != sOrigPad[1]) {
                v.setPadding(sOrigPad[0], v.getPaddingTop(), sOrigPad[1], v.getPaddingBottom());
            }
            sOrigPad = null;
        }
    }

    private static void applyClockRowGap(View root) {
        if (sRightClockContainerId == 0) return;
        View v = sRightClockRef.get();
        if (v == null || !v.isAttachedToWindow() || v.getRootView() != root) {
            v = root.findViewById(sRightClockContainerId);
            sRightClockRef = new WeakReference<>(v);
        }
        if (v == null || !(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
        int[] orig = sOrigItemGap.get(v);
        int gapDp = sPrefItemSpacing;
        if (gapDp < 0) {
            if (orig != null) {
                sOrigItemGap.remove(v);
                lp.setMarginStart(orig[0]);
                v.setLayoutParams(lp);
            }
            return;
        }
        if (orig == null) {
            orig = new int[]{lp.getMarginStart()};
            sOrigItemGap.put(v, orig);
        }
        int px = Math.round(gapDp * v.getResources().getDisplayMetrics().density);
        if (lp.getMarginStart() != px) {
            lp.setMarginStart(px);
            v.setLayoutParams(lp);
        }
    }

    private static void applyOneConnectionIcon(HookEntry mod, View root) {
        if (sMobileSignalId == 0 || sStatusIconsId == 0 || sWifiSignalId == 0) return;
        View box = sMobileBox.get();
        if (box == null || !box.isAttachedToWindow() || box.getRootView() != root) {
            View m = root.findViewById(sMobileSignalId);
            View row = root.findViewById(sStatusIconsId);
            box = null;
            if (m != null && row != null) {
                View cur = m;
                while (cur != null && cur.getParent() != row) {
                    ViewParent p = cur.getParent();
                    cur = p instanceof View ? (View) p : null;
                }
                box = cur;
            }
            sMobileBox = new WeakReference<>(box);
        }
        if (box == null) return;

        View wifi = sWifiRef.get();
        if (wifi == null || !wifi.isAttachedToWindow() || wifi.getRootView() != root) {
            wifi = root.findViewById(sWifiSignalId);
            sWifiRef = new WeakReference<>(wifi);
        }
        boolean wifiUp = wifi != null && wifi.isShown() && wifi.getWidth() > 0;
        boolean wantMerge = sPrefOneConn;

        if (wantMerge && wifiUp) {
            if (hookMobileBox(mod, box)) {
                if (!sMergeHide) {
                    sMergeHide = true;
                    relayoutBox(box);
                }
            }
            sMergeApplied = true;
            if (box.getAlpha() != 0f) box.setAlpha(0f);
        } else if (sMergeApplied || sMergeHide) {
            sMergeApplied = false;
            if (sMergeHide) {
                sMergeHide = false;
                relayoutBox(box);
            }
            if (box.getAlpha() != 1f) box.setAlpha(1f);
        }
    }

    private static void relayoutBox(View box) {
        box.requestLayout();
        if (box.getParent() instanceof View) {
            ((View) box.getParent()).requestLayout();
        }
    }

    private static boolean hookMobileBox(HookEntry mod, View box) {
        if (sMergeHooked) return true;
        if (sMergeHookFailed) return false;
        try {
            Method m = null;
            for (Class<?> k = box.getClass(); k != null && m == null; k = k.getSuperclass()) {
                try {
                    m = k.getDeclaredMethod("isIconVisible");
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (m == null || m.getReturnType() != boolean.class || Modifier.isAbstract(m.getModifiers())) {
                sMergeHookFailed = true;
                return false;
            }
            sMobileCls = box.getClass();
            mod.hook(m).intercept(chain -> {
                if (sMergeHide && sMobileCls.isInstance(chain.getThisObject())) {
                    return false;
                }
                return chain.proceed();
            });
            sMergeHooked = true;
            Log.i(TAG, "Hooked mobile icon isIconVisible() on " + sMobileCls.getName());
            return true;
        } catch (Throwable t) {
            sMergeHookFailed = true;
            Log.w(TAG, "hookMobileBox failed: " + t.getMessage());
            return false;
        }
    }

    private static void syncBackButton(TextView clock) {
        boolean want = sPrefBackBtn;
        if (!(clock.getParent() instanceof LinearLayout)) return;
        LinearLayout parent = (LinearLayout) clock.getParent();

        TextView backBtn = sBackBtn.get();
        if (backBtn != null && backBtn.getParent() != parent) {
            if (backBtn.getParent() instanceof ViewGroup) {
                ((ViewGroup) backBtn.getParent()).removeView(backBtn);
            }
            backBtn = null;
            sBackBtn = new WeakReference<>(null);
        }
        if (!want) {
            if (backBtn != null && backBtn.getVisibility() != View.GONE) {
                backBtn.setVisibility(View.GONE);
            }
            return;
        }
        if (backBtn == null) {
            Context ctx = clock.getContext();
            TextView btn = new TextView(ctx);
            btn.setTag(TAG_BACK_BTN);
            btn.setText("\u2039");
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setGravity(Gravity.CENTER);
            float d = ctx.getResources().getDisplayMetrics().density;
            int pad = Math.round(6 * d);
            btn.setPadding(pad, 0, pad, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.gravity = Gravity.CENTER_VERTICAL;
            lp.setMarginEnd(Math.round(4 * d));
            parent.addView(btn, 0, lp);
            backBtn = btn;
            sBackBtn = new WeakReference<>(btn);
        }
        if (backBtn.getVisibility() != View.VISIBLE) {
            backBtn.setVisibility(View.VISIBLE);
        }
        int color = clock.getCurrentTextColor();
        if (backBtn.getCurrentTextColor() != color) {
            backBtn.setTextColor(color);
        }
    }

    // ------------------------------------------------------------------ Network Speed Meter

    private static void syncNetSpeed(View root, TextView clock) {
        boolean want = sPrefNetSpeed;
        LinearLayout parent = null;
        boolean inSystemIcons = false;
        View si = sSystemIconsRef.get();
        if (si == null || !si.isAttachedToWindow() || si.getRootView() != root) {
            si = sSystemIconsId != 0 ? root.findViewById(sSystemIconsId) : null;
            sSystemIconsRef = new WeakReference<>(si);
        }
        if (si instanceof LinearLayout) {
            parent = (LinearLayout) si;
            inSystemIcons = true;
        } else if (clock.getParent() instanceof LinearLayout) {
            parent = (LinearLayout) clock.getParent();
        }
        if (parent == null) return;

        TextView netSpeed = sNetSpeedView.get();
        if (netSpeed != null && netSpeed.getParent() != parent) {
            if (netSpeed.getParent() instanceof ViewGroup) {
                ((ViewGroup) netSpeed.getParent()).removeView(netSpeed);
            }
            netSpeed = null;
            sNetSpeedView = new WeakReference<>(null);
            sNetSpeedLastMode = -1;
        }

        if (!want) {
            stopNetSpeedLoop();
            if (netSpeed != null && netSpeed.getVisibility() != View.GONE) {
                netSpeed.setVisibility(View.GONE);
            }
            return;
        }

        if (netSpeed == null) {
            Context ctx = clock.getContext();
            TextView tv = new TextView(ctx);
            tv.setTag(TAG_NET_SPEED);
            tv.setIncludeFontPadding(false);
            tv.setFontFeatureSettings("tnum");
            tv.setTypeface(clock.getTypeface());
            tv.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            float d = ctx.getResources().getDisplayMetrics().density;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.gravity = Gravity.CENTER_VERTICAL;
            lp.setMarginStart(Math.round(4 * d));
            lp.setMarginEnd(Math.round(4 * d));
            int insertIdx = 0;
            if (!inSystemIcons) {
                int clkIdx = parent.indexOfChild(clock);
                insertIdx = clkIdx >= 0 ? clkIdx + 1 : parent.getChildCount();
            }
            parent.addView(tv, insertIdx, lp);
            netSpeed = tv;
            sNetSpeedView = new WeakReference<>(tv);
            sNetSpeedLastMode = -1;
        }

        int color = clock.getCurrentTextColor();
        if (netSpeed.getCurrentTextColor() != color) {
            netSpeed.setTextColor(color);
        }

        int mode = sPrefNetSpeedMode;
        if (mode != sNetSpeedLastMode) {
            if (mode == 1) {
                netSpeed.setSingleLine(false);
                netSpeed.setMaxLines(2);
                netSpeed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f);
                netSpeed.setLineSpacing(0f, 0.85f);
            } else {
                netSpeed.setSingleLine(true);
                netSpeed.setMaxLines(1);
                netSpeed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                netSpeed.setLineSpacing(0f, 1.0f);
            }
            sNetSpeedLastMode = mode;
        }

        startNetSpeedLoop();
    }

    private static void startNetSpeedLoop() {
        if (sNetSpeedRunning) return;
        sNetSpeedRunning = true;
        if (sNetSpeedTick == null) {
            sNetSpeedTick = new Runnable() {
                @Override
                public void run() {
                    if (!sNetSpeedRunning) return;
                    long delay = updateNetSpeedOnce();
                    if (sNetSpeedRunning) {
                        MAIN.postDelayed(this, delay);
                    }
                }
            };
        }
        MAIN.removeCallbacks(sNetSpeedTick);
        MAIN.post(sNetSpeedTick);
    }

    private static void stopNetSpeedLoop() {
        sNetSpeedRunning = false;
        if (sNetSpeedTick != null) {
            MAIN.removeCallbacks(sNetSpeedTick);
        }
        sLastNetRx = -1L;
        sLastNetTx = -1L;
        sLastNetTimeMs = 0L;
    }

    private static long updateNetSpeedOnce() {
        TextView tv = sNetSpeedView.get();
        if (!sPrefNetSpeed) {
            stopNetSpeedLoop();
            if (tv != null && tv.getVisibility() != View.GONE) {
                tv.setVisibility(View.GONE);
            }
            return 1000L;
        }
        if (!isInteractive()) {
            sLastNetRx = -1L;
            sLastNetTx = -1L;
            sLastNetTimeMs = 0L;
            return 3000L;
        }
        if (tv == null || !tv.isAttachedToWindow()) {
            return 1000L;
        }

        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        long now = SystemClock.elapsedRealtime();

        if (rx < 0 || tx < 0 || sLastNetRx < 0 || sLastNetTx < 0 || now <= sLastNetTimeMs) {
            sLastNetRx = rx;
            sLastNetTx = tx;
            sLastNetTimeMs = now;
            if (sPrefNetSpeedAutoHide) {
                if (tv.getVisibility() != View.GONE) tv.setVisibility(View.GONE);
            } else {
                int mode = sPrefNetSpeedMode;
                tv.setText(mode == 1 ? "\u21930B\n\u21910B" : "0 B/s");
                if (tv.getVisibility() != View.VISIBLE) tv.setVisibility(View.VISIBLE);
            }
            return 1000L;
        }

        long dt = now - sLastNetTimeMs;
        long rxBps = Math.max(0L, (rx - sLastNetRx) * 1000L / dt);
        long txBps = Math.max(0L, (tx - sLastNetTx) * 1000L / dt);
        sLastNetRx = rx;
        sLastNetTx = tx;
        sLastNetTimeMs = now;

        int mode = sPrefNetSpeedMode;
        boolean autoHide = sPrefNetSpeedAutoHide;
        long activeBps = (mode == 2) ? rxBps : (rxBps + txBps);

        if (autoHide && activeBps < 1024L) {
            if (tv.getVisibility() != View.GONE) tv.setVisibility(View.GONE);
        } else {
            String text;
            if (mode == 1) {
                text = "\u2193" + formatSpeed(rxBps, true) + "\n\u2191" + formatSpeed(txBps, true);
            } else if (mode == 2) {
                text = formatSpeed(rxBps, false);
            } else {
                text = formatSpeed(rxBps + txBps, false);
            }
            if (!text.contentEquals(tv.getText())) {
                tv.setText(text);
            }
            if (tv.getVisibility() != View.VISIBLE) {
                tv.setVisibility(View.VISIBLE);
            }
        }
        return 1000L;
    }

    static String formatSpeed(long bps, boolean compact) {
        if (bps < 1024L) {
            return compact ? (bps + "B") : (bps + " B/s");
        }
        double kb = bps / 1024.0;
        if (kb < 1000.0) {
            String num = kb < 100.0
                    ? String.format(Locale.US, "%.1f", kb)
                    : String.format(Locale.US, "%.0f", kb);
            return compact ? (num + "K") : (num + " KB/s");
        }
        double mb = kb / 1024.0;
        String num = mb < 100.0
                ? String.format(Locale.US, "%.1f", mb)
                : String.format(Locale.US, "%.0f", mb);
        return compact ? (num + "M") : (num + " MB/s");
    }

    // ------------------------------------------------------------------ Burn-in Shift Loop

    private static void startShiftLoop() {
        if (sShiftTick != null) return;
        sShiftTick = new Runnable() {
            @Override
            public void run() {
                MAIN.removeCallbacks(this);
                boolean on = burnInEnabled(sModule) && isInteractive();
                applyPixelShift(on);
                MAIN.postDelayed(this, 120_000L);
            }
        };
        MAIN.postDelayed(sShiftTick, 15_000L);
    }

    private static boolean isInteractive() {
        try {
            PowerManager pm = sAppCtx != null ? sAppCtx.getSystemService(PowerManager.class) : null;
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    private static void applyPixelShift(boolean on) {
        View root = sStatusRoot.get();
        View row = (root != null && sStatusContentsId != 0) ? root.findViewById(sStatusContentsId) : null;
        View old = sShiftedRef.get();
        if (old != null && old != row) {
            if (old.getTranslationX() == sLastShiftX && old.getTranslationY() == sLastShiftY) {
                old.setTranslationX(sLastShiftX - sCurShift[0]);
                old.setTranslationY(sLastShiftY - sCurShift[1]);
            }
            sCurShift = new int[]{0, 0};
            sShiftedRef = new WeakReference<>(null);
        }
        if (row == null) return;
        if (row == old && (row.getTranslationX() != sLastShiftX || row.getTranslationY() != sLastShiftY)) {
            sCurShift = new int[]{0, 0};
        }
        float baseX = row.getTranslationX() - sCurShift[0];
        float baseY = row.getTranslationY() - sCurShift[1];
        if (on) {
            sShiftStep = (sShiftStep + 1) % SHIFT.length;
            sCurShift = SHIFT[sShiftStep].clone();
        } else {
            sCurShift = new int[]{0, 0};
        }
        row.setTranslationX(baseX + sCurShift[0]);
        row.setTranslationY(baseY + sCurShift[1]);
        sLastShiftX = row.getTranslationX();
        sLastShiftY = row.getTranslationY();
        sShiftedRef = new WeakReference<>(row);
    }

    // ------------------------------------------------------------------ 6. Touch Router

    private static void hookTouchRouter(HookEntry module, ClassLoader cl) {
        try {
            Class<?> sbWinCls = cl.loadClass("com.android.systemui.statusbar.window.StatusBarWindowView");
            Method dispatch = sbWinCls.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
            module.hook(dispatch).intercept(chain -> {
                Object thiz = chain.getThisObject();
                View statusRoot = sStatusRoot.get();
                if ((statusRoot == null || thiz == statusRoot) && !chain.getArgs().isEmpty()) {
                    Object arg = chain.getArg(0);
                    if (arg instanceof MotionEvent && thiz instanceof View) {
                        if (!sInitDone) {
                            initOnce(((View) thiz).getContext());
                        }
                        if (sStatusRoot.get() == null) {
                            sStatusRoot = new WeakReference<>((View) thiz);
                        }
                        onStatusBarTouch(module, (View) thiz, (MotionEvent) arg);
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked StatusBarWindowView#dispatchTouchEvent");
            return;
        } catch (Throwable t) {
            module.reportIssue("systemui", "StatusBarWindowView#dispatchTouchEvent", t);
        }

        try {
            Method dispatch = ViewGroup.class.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
            module.hook(dispatch).intercept(chain -> {
                if (chain.getThisObject() == sStatusRoot.get() && !chain.getArgs().isEmpty()) {
                    Object arg = chain.getArg(0);
                    if (arg instanceof MotionEvent) {
                        onStatusBarTouch(module, (View) chain.getThisObject(), (MotionEvent) arg);
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked ViewGroup#dispatchTouchEvent");
        } catch (Throwable t) {
            Log.w(TAG, "ViewGroup#dispatchTouchEvent hook failed: " + t.getMessage());
        }
    }

    private static void onStatusBarTouch(HookEntry mod, View root, MotionEvent e) {
        try {
            Context ctx = root.getContext();
            int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
            int action = e.getActionMasked();

            if (action == MotionEvent.ACTION_DOWN) {
                cancelLongPress();
                sDownX = e.getRawX();
                sDownY = e.getRawY();
                sMoved = false;
                sLongFired = false;
                sTouchBack = false;
                sTouchBg = false;
                sDownTarget = "empty";

                TextView backBtn = sBackBtn.get();
                if (backBtn != null && hitView(backBtn, sDownX, sDownY)) {
                    sTouchBack = true;
                    return;
                }

                sDownTarget = hitTestTarget(root, sDownX, sDownY);
                if (!"empty".equals(sDownTarget)) {
                    String longAct = actionPref(PREF_SB_LONG_PREFIX, sDownTarget);
                    if (!StatusBarActions.ACTION_NONE.equals(longAct)) {
                        final String act = longAct;
                        final String tgt = sDownTarget;
                        sLongPressTask = () -> {
                            sLongPressTask = null;
                            if (!sMoved) {
                                sLongFired = true;
                                Log.i(TAG, "StatusBar long-press target=" + tgt + " action=" + act);
                                haptic(root, ctx, true);
                                StatusBarActions.execute(ctx, act);
                            }
                        };
                        MAIN.postDelayed(sLongPressTask, ViewConfiguration.getLongPressTimeout());
                    }
                } else {
                    sTouchBg = sPrefDoubleTapSleep;
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (!sMoved && (Math.abs(e.getRawX() - sDownX) > slop || Math.abs(e.getRawY() - sDownY) > slop)) {
                    sMoved = true;
                    sTouchBg = false;
                    sTouchBack = false;
                    cancelLongPress();
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                sTouchBg = false;
                sTouchBack = false;
                cancelLongPress();
            } else if (action == MotionEvent.ACTION_UP) {
                cancelLongPress();
                if (!sMoved && !sLongFired) {
                    if (sTouchBack) {
                        Log.i(TAG, "StatusBar gesture target=back action=back");
                        haptic(root, ctx, false);
                        StatusBarActions.execute(ctx, StatusBarActions.ACTION_BACK);
                    } else if (!"empty".equals(sDownTarget)) {
                        String tapAct = actionPref(PREF_SB_TAP_PREFIX, sDownTarget);
                        if (!StatusBarActions.ACTION_NONE.equals(tapAct)) {
                            Log.i(TAG, "StatusBar gesture target=" + sDownTarget + " action=" + tapAct);
                            haptic(root, ctx, false);
                            StatusBarActions.execute(ctx, tapAct);
                        }
                    } else if (sTouchBg && (e.getEventTime() - e.getDownTime() < 350L)) {
                        long now = e.getEventTime();
                        float dtSlop = slop * 3f;
                        if (now - sLastBgTapMs < ViewConfiguration.getDoubleTapTimeout()
                                && Math.abs(e.getRawX() - sLastBgX) < dtSlop * 3f) {
                            sLastBgTapMs = 0L;
                            Log.i(TAG, "StatusBar gesture target=empty action=sleep");
                            haptic(root, ctx, false);
                            StatusBarActions.execute(ctx, StatusBarActions.ACTION_SLEEP);
                        } else {
                            sLastBgTapMs = now;
                            sLastBgX = e.getRawX();
                        }
                    }
                }
                sTouchBg = false;
                sTouchBack = false;
            }
        } catch (Throwable t) {
            Log.w(TAG, "onStatusBarTouch error: " + t.getMessage());
        }
    }

    private static void haptic(View v, Context ctx, boolean isLong) {
        StatusBarActions.performHaptic(
                v,
                ctx,
                sPrefTapVibrate,
                sPrefTapVibrateStrength,
                isLong);
    }

    private static void cancelLongPress() {
        if (sLongPressTask != null) {
            MAIN.removeCallbacks(sLongPressTask);
            sLongPressTask = null;
        }
    }

    private static String hitTestTarget(View root, float x, float y) {
        View bat = findBattery(root);
        if (bat != null && hitView(bat, x, y)) return "battery";
        TextView clock = sClockRef.get();
        if (clock != null && hitView(clock, x, y)) return "clock";
        if (sWifiSignalId != 0) {
            View wifi = root.findViewById(sWifiSignalId);
            if (wifi != null && hitView(wifi, x, y)) return "wifi";
        }
        if (sMobileSignalId != 0 && !sMergeHide) {
            View mobile = root.findViewById(sMobileSignalId);
            if (mobile != null && hitView(mobile, x, y)) return "mobile";
        }
        if (hitCutout(root, x, y)) return "camera_hole";
        return "empty";
    }

    private static View findBattery(View root) {
        if (root == null) return null;
        if (sBatteryComposableId != 0) {
            View b = root.findViewById(sBatteryComposableId);
            if (b != null && b.isShown() && b.getWidth() > 0) return b;
        }
        if (sBatteryId != 0) {
            View b = root.findViewById(sBatteryId);
            if (b != null && b.isShown() && b.getWidth() > 0) return b;
        }
        if (sSystemIconsId != 0) {
            View si = root.findViewById(sSystemIconsId);
            if (si instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) si;
                for (int i = g.getChildCount() - 1; i >= 0; i--) {
                    View c = g.getChildAt(i);
                    if (c.isShown() && c.getWidth() > 0 && c.getClass().getName().contains("ComposeView")) {
                        return c;
                    }
                }
            }
        }
        return null;
    }

    private static boolean hitView(View v, float x, float y) {
        if (v == null || !v.isShown() || v.getWidth() <= 0) return false;
        v.getLocationOnScreen(sLoc);
        float slack = 4f * v.getResources().getDisplayMetrics().density;
        return x >= sLoc[0] - slack && x <= sLoc[0] + v.getWidth() + slack
                && y >= sLoc[1] - slack && y <= sLoc[1] + v.getHeight() + slack;
    }

    private static boolean hitCutout(View root, float x, float y) {
        try {
            WindowInsets wi = root.getRootWindowInsets();
            DisplayCutout dc = wi != null ? wi.getDisplayCutout() : null;
            if (dc == null) return false;
            float slack = 14f * root.getResources().getDisplayMetrics().density;
            for (Rect r : dc.getBoundingRects()) {
                if (r.top > 0 || r.isEmpty()) continue;
                if (x >= r.left - slack && x <= r.right + slack && y <= r.bottom + slack) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    // ------------------------------------------------------------------ 7. Restart & Pref Observers

    private static void registerRestartTriggers(Context ctx) {
        try {
            ctx.getContentResolver().registerContentObserver(
                    Settings.Global.CONTENT_URI,
                    true,
                    new ContentObserver(MAIN) {
                        @Override
                        public void onChange(boolean selfChange, Uri uri) {
                            String seg = uri != null ? uri.getLastPathSegment() : null;
                            try {
                                if (seg != null && !seg.isEmpty()
                                        && !"global".equals(seg)
                                        && !SETTING_LOW_POWER.equals(seg)
                                        && !SETTING_PMS_RATE_ENABLED.equals(seg)
                                        && !seg.startsWith(GLOBAL_PREFIX)) {
                                    return;
                                }
                            } catch (Throwable ignored) {
                            }
                            refreshPrefCache(sModule);
                            applyPsmRefreshRate(ctx);
                            syncStatusBar();
                            // pref writes must re-layout the status bar so the battery remeasures
                            View root = sStatusRoot.get();
                            if (root != null) {
                                root.requestLayout();
                                root.invalidate();
                            }
                        }
                    });
        } catch (Throwable t) {
            Log.w(TAG, "Settings.Global pref observer failed: " + t.getMessage());
        }

        try {
            final long initialVal = Settings.Global.getLong(ctx.getContentResolver(), CMD_RESTART_SYSUI, 0L);
            ctx.getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(CMD_RESTART_SYSUI),
                    false,
                    new ContentObserver(MAIN) {
                        @Override
                        public void onChange(boolean selfChange) {
                            long currentVal = Settings.Global.getLong(ctx.getContentResolver(), CMD_RESTART_SYSUI, 0L);
                            if (currentVal != initialVal && currentVal > 0L) {
                                Log.i(TAG, "Restarting SystemUI via Settings.Global observer");
                                MAIN.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 200L);
                            }
                        }
                    });
        } catch (Throwable t) {
            Log.w(TAG, "Settings.Global restart observer failed: " + t.getMessage());
        }
    }

    /**
     * Raises the panel rate while power saving is on by writing the settings DisplayModeDirector
     * observes. Samsung's 60 Hz cap lives in refresh_rate_mode; peak_refresh_rate caps 90 Hz to 96.
     */
    private static void applyPsmRefreshRate(Context ctx) {
        try {
            ContentResolver cr = ctx.getContentResolver();
            int want = Settings.Global.getInt(cr, SETTING_LOW_POWER, 0) != 0
                    ? PsmRefreshRate.effectiveRate(sPrefPsmRate) : 0;
            int applied = Settings.Global.getInt(cr, STATE_PSM_APPLIED, 0);
            if (want > 0) {
                // Never trust the bookkeeping alone: the power-saving service rewrites
                // pms_settings_refresh_rate_enabled back to the 60 Hz cap by itself, so re-assert
                // whenever the live settings no longer match what the pref asks for.
                if (applied == want && psmRateInEffect(cr, want)) return;
                if (applied == 0) {
                    Settings.Global.putInt(cr, STATE_PSM_PREV_MODE,
                            Settings.Secure.getInt(cr, SECURE_REFRESH_RATE_MODE, 0));
                    Settings.Global.putString(cr, STATE_PSM_PREV_PEAK,
                            Settings.System.getString(cr, SETTING_PEAK_REFRESH_RATE));
                    Settings.Global.putInt(cr, STATE_PSM_PREV_PMS,
                            Settings.Global.getInt(cr, SETTING_PMS_RATE_ENABLED, 1));
                }
                // Both are needed: the Samsung flag drops the 60 Hz cap, the mode vote lets it adapt.
                Settings.Global.putInt(cr, SETTING_PMS_RATE_ENABLED, 0);
                Settings.Secure.putInt(cr, SECURE_REFRESH_RATE_MODE, 1);
                Settings.System.putString(cr, SETTING_PEAK_REFRESH_RATE,
                        want >= 120 ? null : want + ".0");
                Settings.Global.putInt(cr, STATE_PSM_APPLIED, want);
                Log.i(TAG, "PSM refresh rate applied: " + want + " Hz");
            } else {
                if (applied == 0) return;
                Settings.Global.putInt(cr, SETTING_PMS_RATE_ENABLED,
                        Settings.Global.getInt(cr, STATE_PSM_PREV_PMS, 1));
                Settings.Secure.putInt(cr, SECURE_REFRESH_RATE_MODE,
                        Settings.Global.getInt(cr, STATE_PSM_PREV_MODE, 0));
                Settings.System.putString(cr, SETTING_PEAK_REFRESH_RATE,
                        Settings.Global.getString(cr, STATE_PSM_PREV_PEAK));
                Settings.Global.putInt(cr, STATE_PSM_APPLIED, 0);
                Log.i(TAG, "PSM refresh rate restored to stock");
            }
        } catch (Throwable t) {
            Log.w(TAG, "PSM refresh rate apply failed: " + t);
        }
    }

    /** True only while the live refresh-rate settings still carry our override. */
    private static boolean psmRateInEffect(ContentResolver cr, int want) {
        if (Settings.Global.getInt(cr, SETTING_PMS_RATE_ENABLED, 1) != 0) return false;
        if (Settings.Secure.getInt(cr, SECURE_REFRESH_RATE_MODE, 0) != 1) return false;
        String peak = Settings.System.getString(cr, SETTING_PEAK_REFRESH_RATE);
        if (want >= 120) return peak == null || peak.isEmpty();
        try {
            return peak != null && Math.abs(Float.parseFloat(peak) - want) < 0.5f;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static void applyPillWidth(Object state) {
        try {
            if (fPillWidth == null) {
                Class<?> cls = state.getClass();
                Field w = cls.getDeclaredField("totalWidthPx");
                w.setAccessible(true);
                Field iw = cls.getDeclaredField("iconWidthPx");
                iw.setAccessible(true);
                fPillIcon = iw;
                Field th = cls.getDeclaredField("totalHeightPx");
                th.setAccessible(true);
                fPillHeight = th;
                fPillWidth = w;
            }
            Integer cached = sPillOriginalWidth.get(state);
            int original;
            if (cached != null) {
                original = cached;
            } else {
                original = fPillWidth.getInt(state);
                sPillOriginalWidth.put(state, original);
            }
            int target = original;
            int pct = Math.min(100, sPrefPillWidth);
            // widest shrink that still keeps a capsule around the icon: icon plus a small gap
            int minW = fPillIcon.getInt(state) + Math.round(fPillHeight.getInt(state) * 0.25f);
            if (sPrefHideBatteryPct && pct > 0 && original > minW) {
                target = original - Math.round((original - minW) * pct / 100f);
            }
            if (fPillWidth.getInt(state) != target) {
                fPillWidth.setInt(state, target);
                Log.i(TAG, "pill width " + original + " -> " + target
                        + " pct=" + pct + " hide=" + sPrefHideBatteryPct + " min=" + minW);
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ reflection utils

    private static Field findField(Class<?> cls, String name) {
        return HookEntry.findField(cls, name);
    }

    private static Method findMethod(Class<?> cls, String name, Class<?>... paramTypes) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, paramTypes);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
            }
        }
        try {
            return cls.getMethod(name, paramTypes);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static void setFieldInt(Object target, String name, int value) {
        if (target == null) return;
        Field f = HookEntry.findField(target.getClass(), name);
        if (f == null) return;
        try {
            f.setInt(target, value);
        } catch (Throwable ignored) {
        }
    }
}
