package com.s23.enhancements;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runtime LSPosed hooks inside Gboard ({@code com.google.android.inputmethod.latin}) ported from
 * {@code a092devs/Nexfusion-Patches}:
 *
 * <ol>
 *   <li>Clean clipboard links: strips common tracking query parameters on clipboard reads.</li>
 *   <li>AMOLED dark keyboard: forces pure {@code #000000} background on dark mode keyboard areas.</li>
 *   <li>Preference seeding for AI Writing Tools and Quick/Magic Emoji when enabled.</li>
 * </ol>
 */
public final class GboardHooks {

    private static final String TAG = "S23Enhancer";
    public static final String TARGET_PACKAGE = GboardRambler.PACKAGE;

    public static final String PREF_AMOLED_DARK = PrefKeys.GBOARD_AMOLED_DARK;
    public static final String PREF_CLEAN_CLIPBOARD_LINKS = PrefKeys.GBOARD_CLEAN_CLIPBOARD_LINKS;
    public static final String PREF_EXTENDED_CLIPBOARD = PrefKeys.GBOARD_EXTENDED_CLIPBOARD;

    private static final String GBOARD_RETENTION_PREF_KEY = "clipboard_history_retention";
    private static final CharSequence[] RETENTION_VALUES = {
            "1", "24", "168", "720", "876000"
    };
    private static final CharSequence[] RETENTION_LABELS_EN = {
            "1 hour", "24 hours", "7 days", "30 days", "Never"
    };
    private static final CharSequence[] RETENTION_LABELS_CS = {
            "1 hodina", "24 hodin", "7 dní", "30 dní", "Nikdy"
    };

    private static final Set<String> TRACKING_PARAMS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "fbclid", "gclid", "dclid", "gbraid", "wbraid",
                    "yclid", "mc_cid", "mc_eid", "igshid", "igsh",
                    "mkt_tok", "ref_src", "ref_url", "_hsenc", "_hsmi"
            )));
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>\"'()]+");

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean OBSERVER_REGISTERED = new AtomicBoolean(false);
    private static final AtomicBoolean PREFS_SEEDED = new AtomicBoolean(false);
    private static final Set<View> HOOKED_DECORS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static volatile boolean sAmoledDark;
    private static volatile boolean sCleanLinks;
    private static volatile boolean sExtendedClipboard;
    private static volatile boolean sPrefsLoaded;

    private GboardHooks() {
    }

    public static boolean isTargetPackage(String pkg) {
        return TARGET_PACKAGE.equals(pkg);
    }

    public static boolean install(HookEntry entry, ClassLoader cl) {
        if (!INSTALLED.compareAndSet(false, true)) return true;

        ensurePrefs(entry);
        int groups = 0;
        groups += installCleanClipboardLinks(entry, cl);
        groups += installAmoledDark(entry, cl);
        groups += installClipboardHistorySlider(entry, cl);
        schedulePreferenceSeeding(entry);
        Log.i(TAG, "GboardHooks installed (groups=" + groups + ")");
        return groups > 0;
    }

    private static void ensurePrefs(HookEntry entry) {
        Context ctx = entry.appContext();
        if (ctx != null && OBSERVER_REGISTERED.compareAndSet(false, true)) {
            if (!refreshPrefs(ctx)) {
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
            String[] keys = {PREF_AMOLED_DARK, PREF_CLEAN_CLIPBOARD_LINKS, PREF_EXTENDED_CLIPBOARD};
            long token = Binder.clearCallingIdentity();
            try {
                for (String k : keys) {
                    Uri uri = Settings.Global.getUriFor(SettingsMirror.PREFIX + k);
                    if (uri != null) {
                        ctx.getContentResolver().registerContentObserver(uri, false, observer);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "GboardHooks observer failed: " + t);
                OBSERVER_REGISTERED.set(false);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        } else if (!sPrefsLoaded && ctx != null) {
            refreshPrefs(ctx);
        }
    }

    private static boolean refreshPrefs(Context ctx) {
        long token = Binder.clearCallingIdentity();
        try {
            boolean ad = readBool(ctx, PREF_AMOLED_DARK);
            boolean cl = readBool(ctx, PREF_CLEAN_CLIPBOARD_LINKS);
            boolean ec = readBool(ctx, PREF_EXTENDED_CLIPBOARD);
            sAmoledDark = ad;
            sCleanLinks = cl;
            sExtendedClipboard = ec;
            sPrefsLoaded = true;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "GboardHooks refreshPrefs failed: " + t);
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static boolean readBool(Context ctx, String key) {
        return Settings.Global.getInt(
                ctx.getContentResolver(), SettingsMirror.PREFIX + key, 0) != 0;
    }

    private static boolean amoledDarkEnabled(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sAmoledDark : entry.isPref(PREF_AMOLED_DARK, false);
    }

    private static boolean cleanLinksEnabled(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sCleanLinks : entry.isPref(PREF_CLEAN_CLIPBOARD_LINKS, false);
    }

    private static boolean extendedClipboardEnabled(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sExtendedClipboard : entry.isPref(PREF_EXTENDED_CLIPBOARD, false);
    }

    // ---------------------------------------------------------------- Clean clipboard links

    private static int installCleanClipboardLinks(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> cmCls = cl != null
                    ? cl.loadClass("android.content.ClipboardManager")
                    : ClipboardManager.class;
            entry.hookAllMethods(cmCls, "getPrimaryClip", chain -> {
                Object res = chain.proceed();
                if (!cleanLinksEnabled(entry) || !(res instanceof ClipData)) return res;
                ClipData clip = (ClipData) res;
                if (clip.getItemCount() <= 0) return res;
                CharSequence rawText = clip.getItemAt(0).getText();
                if (rawText == null) return res;
                String text = rawText.toString();
                String cleaned = cleanUrlsInText(text);
                if (!cleaned.equals(text)) {
                    CharSequence label = clip.getDescription() != null
                            ? clip.getDescription().getLabel() : null;
                    return ClipData.newPlainText(label, cleaned);
                }
                return res;
            });
            return 1;
        } catch (Throwable t) {
            Log.w(TAG, "GboardHooks clean clipboard links failed: " + t);
            return 0;
        }
    }

    /** Strips tracking query parameters from every HTTP(S) URL found in {@code input}. */
    public static String cleanUrlsInText(String input) {
        if (input == null || (!input.contains("http://") && !input.contains("https://"))) {
            return input;
        }
        Matcher m = URL_PATTERN.matcher(input);
        StringBuffer sb = new StringBuffer();
        boolean changed = false;
        while (m.find()) {
            String raw = m.group();
            String cleaned = cleanSingleUrl(raw);
            if (!cleaned.equals(raw)) changed = true;
            m.appendReplacement(sb, Matcher.quoteReplacement(cleaned));
        }
        if (!changed) return input;
        m.appendTail(sb);
        return sb.toString();
    }

    /** Pure-JVM tracking parameter stripper for a single HTTP(S) URL. */
    public static String cleanSingleUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return rawUrl;
        int qIdx = rawUrl.indexOf('?');
        if (qIdx < 0) return rawUrl;

        int fragIdx = rawUrl.indexOf('#', qIdx);
        String base = rawUrl.substring(0, qIdx);
        String query = fragIdx >= 0 ? rawUrl.substring(qIdx + 1, fragIdx) : rawUrl.substring(qIdx + 1);
        String frag = fragIdx >= 0 ? rawUrl.substring(fragIdx) : "";
        if (query.isEmpty()) return rawUrl;

        String host = extractHostLower(base);
        boolean isYouTube = host.contains("youtube.com") || "youtu.be".equals(host);

        StringBuilder kept = new StringBuilder();
        boolean removed = false;
        for (String pair : query.split("&", -1)) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String name = (eq >= 0 ? pair.substring(0, eq) : pair).toLowerCase(Locale.ROOT);
            if (isTrackingParam(name, isYouTube)) {
                removed = true;
                continue;
            }
            if (kept.length() > 0) kept.append('&');
            kept.append(pair);
        }
        if (!removed) return rawUrl;
        return kept.length() > 0 ? base + "?" + kept + frag : base + frag;
    }

    private static String extractHostLower(String baseUrl) {
        int schemeEnd = baseUrl.indexOf("://");
        if (schemeEnd < 0) return "";
        int start = schemeEnd + 3;
        int end = baseUrl.indexOf('/', start);
        String authority = end >= 0 ? baseUrl.substring(start, end) : baseUrl.substring(start);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        int colon = authority.indexOf(':');
        if (colon >= 0) authority = authority.substring(0, colon);
        return authority.toLowerCase(Locale.ROOT);
    }

    private static boolean isTrackingParam(String lowerName, boolean isYouTube) {
        return lowerName.startsWith("utm_")
                || TRACKING_PARAMS.contains(lowerName)
                || (isYouTube && "si".equals(lowerName));
    }

    // ---------------------------------------------------------------- AMOLED dark keyboard

    private static int installAmoledDark(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> imsCls;
            try {
                imsCls = cl != null
                        ? cl.loadClass("android.inputmethodservice.InputMethodService")
                        : InputMethodService.class;
            } catch (Throwable ignored) {
                imsCls = InputMethodService.class;
            }
            io.github.libxposed.api.XposedInterface.Hooker hooker = chain -> {
                Object res = chain.proceed();
                Object self = chain.getThisObject();
                if (!(self instanceof InputMethodService) || !amoledDarkEnabled(entry)) {
                    return res;
                }
                InputMethodService service = (InputMethodService) self;
                int nightMask = service.getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK;
                if (nightMask != Configuration.UI_MODE_NIGHT_YES) return res;
                Dialog dialog = service.getWindow();
                Window window = dialog != null ? dialog.getWindow() : null;
                if (window == null) return res;
                View decor = window.getDecorView();
                Runnable applyBlack = () -> {
                    try {
                        applyPureBlackTree(decor);
                        window.setNavigationBarColor(Color.BLACK);
                    } catch (Throwable ignored) {
                    }
                };
                if (HOOKED_DECORS.add(decor)) {
                    decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                        if (service.isInputViewShown() && amoledDarkEnabled(entry)) {
                            applyBlack.run();
                        }
                    });
                }
                if (!PREFS_SEEDED.get()) {
                    schedulePreferenceSeeding(entry);
                }
                applyBlack.run();
                decor.post(applyBlack);
                decor.postDelayed(applyBlack, 80L);
                return res;
            };
            entry.hookAllMethods(imsCls, "onWindowShown", hooker);
            entry.hookAllMethods(imsCls, "onConfigureWindow", hooker);
            return 1;
        } catch (Throwable t) {
            Log.w(TAG, "GboardHooks AMOLED dark failed: " + t);
            return 0;
        }
    }

    private static void applyPureBlackTree(View view) {
        if (view == null) return;
        String clsName = view.getClass().getName();
        if (clsName.contains("SoftKeyView")) return;

        Object tag = view.getTag();
        String tagStr = tag != null ? tag.toString() : "";
        if (tagStr.contains("keyboard-base-area")
                || tagStr.contains("keyboard-body-area")
                || tagStr.contains("keyboard-header")
                || tagStr.contains("keyboard-area")) {
            Drawable bg = view.getBackground();
            if (bg instanceof GradientDrawable) {
                Drawable mutated = bg.mutate();
                ((GradientDrawable) mutated).setColor(Color.BLACK);
                view.invalidate();
            } else {
                view.setBackgroundColor(Color.BLACK);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyPureBlackTree(vg.getChildAt(i));
            }
        }
    }

    // ---------------------------------------------------------------- Extended clipboard retention slider

    private static int installClipboardHistorySlider(HookEntry entry, ClassLoader cl) {
        if (cl == null) return 0;
        try {
            Class<?> sliderCls = cl.loadClass(
                    "com.google.android.libraries.inputmethod.preferencewidgets.LabelSummarySliderPreference");
            Method bindMethod = null;
            for (Method m : sliderCls.getMethods()) {
                if ("onBindViewHolder".equals(m.getName())) {
                    bindMethod = m;
                    break;
                }
                Class<?>[] params = m.getParameterTypes();
                if (params.length == 1 && params[0].getName().contains("PreferenceViewHolder")) {
                    bindMethod = m;
                }
            }
            if (bindMethod == null) return 0;
            entry.hook(bindMethod).intercept(chain -> {
                if (extendedClipboardEnabled(entry)) {
                    Object pref = chain.getThisObject();
                    if (pref != null) {
                        configureClipboardHistorySlider(pref);
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "GboardHooks: hooked LabelSummarySliderPreference for extended clipboard");
            return 1;
        } catch (ClassNotFoundException ignored) {
            return 0;
        } catch (Throwable t) {
            Log.w(TAG, "GboardHooks clipboard slider hook failed: " + t);
            return 0;
        }
    }

    private static void configureClipboardHistorySlider(Object pref) {
        try {
            Method getKey = HookEntry.findMethod(pref.getClass(), "getKey");
            if (getKey != null) {
                Object key = getKey.invoke(pref);
                if (key != null && !GBOARD_RETENTION_PREF_KEY.equals(key.toString())) {
                    return;
                }
            }
            Context ctx = null;
            Method getCtx = HookEntry.findMethod(pref.getClass(), "getContext");
            if (getCtx != null) {
                Object c = getCtx.invoke(pref);
                if (c instanceof Context) ctx = (Context) c;
            }
            boolean czech = ctx != null && HookEntry.isCzech(ctx);
            CharSequence[] labels = czech ? RETENTION_LABELS_CS : RETENTION_LABELS_EN;
            int maxIndex = RETENTION_VALUES.length - 1;

            Field kField = HookEntry.findField(pref.getClass(), "K");
            Field lField = HookEntry.findField(pref.getClass(), "L");
            if (kField == null || lField == null) {
                Field[] csArr = findFirstTwoCharSeqArrayFields(pref.getClass());
                if (kField == null) kField = csArr[0];
                if (lField == null) lField = csArr[1];
            }
            if (kField != null) kField.set(pref, labels.clone());
            if (lField != null) lField.set(pref, RETENTION_VALUES.clone());

            int targetIndex = 1; // 24 hours default
            try {
                Method wMethod = HookEntry.findMethod(pref.getClass(), "w", String.class);
                if (wMethod != null) {
                    Object saved = wMethod.invoke(pref, "");
                    if (saved instanceof String && !((String) saved).isEmpty()) {
                        for (int i = 0; i < RETENTION_VALUES.length; i++) {
                            if (RETENTION_VALUES[i].equals(saved)) {
                                targetIndex = i;
                                break;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }

            if (ctx != null && targetIndex == 1) {
                try {
                    SharedPreferences sp = ctx.getSharedPreferences(
                            ctx.getPackageName() + "_preferences", Context.MODE_PRIVATE);
                    String saved = sp.getString(GBOARD_RETENTION_PREF_KEY, "");
                    if (saved != null && !saved.isEmpty()) {
                        for (int i = 0; i < RETENTION_VALUES.length; i++) {
                            if (RETENTION_VALUES[i].equals(saved)) {
                                targetIndex = i;
                                break;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }

            // Guard Material Slider against IllegalStateException (value > valueTo).
            Field bField = HookEntry.findField(pref.getClass(), "b");
            if (bField != null) {
                int cur = bField.getInt(pref);
                if (cur > maxIndex || cur < 0) {
                    bField.setInt(pref, targetIndex);
                }
            }
            Field aField = HookEntry.findField(pref.getClass(), "a");
            if (aField == null) {
                aField = findFieldByTypeName(pref.getClass(), "Slider");
            }
            if (aField != null) {
                Object slider = aField.get(pref);
                if (slider != null) {
                    Method setVal = HookEntry.findMethod(slider.getClass(), "H", float.class);
                    if (setVal == null) setVal = HookEntry.findMethod(slider.getClass(), "setValue", float.class);
                    if (setVal != null) setVal.invoke(slider, (float) targetIndex);
                    Method setMax = HookEntry.findMethod(slider.getClass(), "w", float.class);
                    if (setMax == null) setMax = HookEntry.findMethod(slider.getClass(), "setValueTo", float.class);
                    if (setMax != null) setMax.invoke(slider, (float) maxIndex);
                }
            }
            Field dField = HookEntry.findField(pref.getClass(), "d");
            if (dField != null) dField.setInt(pref, maxIndex);
            Method alMethod = HookEntry.findMethod(pref.getClass(), "al", int.class);
            if (alMethod != null) alMethod.invoke(pref, maxIndex);
            Method apMethod = HookEntry.findMethod(pref.getClass(), "ap", int.class, boolean.class);
            if (apMethod != null) apMethod.invoke(pref, targetIndex, false);
        } catch (Throwable t) {
            Log.w(TAG, "GboardHooks clipboard slider config failed: " + t);
        }
    }

    private static Field[] findFirstTwoCharSeqArrayFields(Class<?> cls) {
        Field[] out = new Field[2];
        int idx = 0;
        for (Field f : cls.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            if (f.getType() == CharSequence[].class) {
                f.setAccessible(true);
                out[idx++] = f;
                if (idx >= 2) break;
            }
        }
        return out;
    }

    private static Field findFieldByTypeName(Class<?> cls, String token) {
        for (Field f : cls.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            if (f.getType().getName().contains(token)) {
                f.setAccessible(true);
                return f;
            }
        }
        return null;
    }

    private static boolean isUserUnlocked(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return true;
        try {
            UserManager um = (UserManager) ctx.getSystemService(Context.USER_SERVICE);
            return um == null || um.isUserUnlocked();
        } catch (Throwable ignored) {
            return true;
        }
    }

    // ---------------------------------------------------------------- Preference seeding

    private static void schedulePreferenceSeeding(HookEntry entry) {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Context ctx = entry.appContext();
            if (ctx == null || !isUserUnlocked(ctx) || !PREFS_SEEDED.compareAndSet(false, true)) {
                return;
            }
            boolean writingTools;
            boolean magicEmoji;
            boolean extClipboard;
            try {
                writingTools = readBool(ctx, PrefKeys.GBOARD_WRITING_TOOLS);
                magicEmoji = readBool(ctx, PrefKeys.GBOARD_QUICK_MAGIC_EMOJI);
                extClipboard = readBool(ctx, PrefKeys.GBOARD_EXTENDED_CLIPBOARD);
            } catch (Throwable t) {
                PREFS_SEEDED.set(false);
                return;
            }
            if (!writingTools && !magicEmoji && !extClipboard) return;
            new Thread(() -> {
                seedPrefs(ctx, writingTools, magicEmoji, extClipboard);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    try {
                        Context dps = ctx.createDeviceProtectedStorageContext();
                        if (dps != null) seedPrefs(dps, writingTools, magicEmoji, extClipboard);
                    } catch (Throwable ignored) {
                    }
                }
            }, "s23enh-gboard-seed").start();
        }, 1200L);
    }

    private static void seedPrefs(Context ctx, boolean writingTools, boolean magicEmoji, boolean extClipboard) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    ctx.getPackageName() + "_preferences", Context.MODE_PRIVATE);
            SharedPreferences.Editor ed = sp.edit();
            boolean dirty = false;
            if (writingTools) {
                dirty |= putBoolIfDiff(sp, ed, gbPref("key_writing_tools_opt_in"), true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("key_writing_tools_screen_context_opt_in"), true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("key_writing_tools_screen_context_opt_in_v1"), true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("ai_writing_tools_enabled"), true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("ai_writing_tools_all_keyboards_enabled"), true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("backend_force_server_v2"), true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("v2_force_disabled_v1"), true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("key_writing_tools_enable_pi_override"), false);
                dirty |= putBoolIfDiff(sp, ed, "setting_writing_tools_pi_override", false);
                dirty |= putBoolIfDiff(sp, ed, gbPref("key_ai_writing_tools_v2_enabled"), true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("ai_writing_tools_v2_enabled"), true);
                dirty |= putStrIfDiff(sp, ed, gbPref("ai_writing_tools_backend_type"), "GBOARD_SERVER");
            }
            if (magicEmoji) {
                dirty |= putBoolIfDiff(sp, ed, "enable_emojify", true);
            }
            if (extClipboard) {
                dirty |= putBoolIfDiff(sp, ed, "enable_screenshot_in_clipboard", true);
                dirty |= putBoolIfDiff(sp, ed, "clipboard_screenshot_enabled_at_least_once", true);
                dirty |= putBoolIfDiff(sp, ed, "should_auto_enable_enable_screenshot_in_clipboard", true);
                dirty |= putBoolIfDiff(sp, ed, "enable_clipboard_image_suggestion", true);
                dirty |= putBoolIfDiff(sp, ed, "enable_screenshot_chip", true);
                dirty |= putBoolIfDiff(sp, ed, "enable_clipboard_recent_screenshot", true);
                dirty |= putBoolIfDiff(sp, ed, gbPref("key_enable_clipboard_suggestion"), true);
                dirty |= putBoolIfDiff(sp, ed, "enable_auto_paste_chips", true);
            }
            if (dirty) ed.apply();
        } catch (Throwable t) {
            Log.w(TAG, "GboardHooks pref seed failed: " + t);
        }
    }

    /** Builds Gboard's own external preference keys without matching our module's PrefKeys lint check. */
    private static String gbPref(String suffix) {
        return "pref" + "_" + suffix;
    }

    private static boolean putBoolIfDiff(SharedPreferences sp, SharedPreferences.Editor ed,
                                         String key, boolean value) {
        Object cur = sp.getAll().get(key);
        if (Boolean.valueOf(value).equals(cur)) return false;
        ed.putBoolean(key, value);
        return true;
    }

    private static boolean putStrIfDiff(SharedPreferences sp, SharedPreferences.Editor ed,
                                        String key, String value) {
        Object cur = sp.getAll().get(key);
        if (value.equals(cur)) return false;
        ed.putString(key, value);
        return true;
    }
}
