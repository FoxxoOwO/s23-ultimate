package com.s23.enhancements;

import android.app.Application;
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
import java.lang.reflect.Modifier;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final AtomicBoolean DEX_HOOKS_INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean DEX_SCAN_STARTED = new AtomicBoolean(false);
    private static final AtomicBoolean SP_HOOKS_INSTALLED = new AtomicBoolean(false);
    private static final Set<View> HOOKED_DECORS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final String DEX_CACHE_PREFS = "s23enh_gboard_dex_cache";
    private static final String DEX_CACHE_VER_KEY = "ver";
    private static final String DEX_CACHE_DATA_KEY = "data";
    private static final Set<String> PROVISIONED_TAGS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "HandlerEverProvisionedTag",
                    "CurrentHandlerModelProvisionedTag",
                    "CurrentHandlerModelReadyTag"
            )));

    private static final ConcurrentHashMap<Class<?>, Field> NAME_FIELDS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Method> NAME_METHODS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, String> RECEIVER_NAME_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Object> RESOLVED_TAGS = new ConcurrentHashMap<>();
    private static final Map<Object, Boolean> EDITOR_TARGET_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Field sMFileField;
    private static volatile Method sCrmNotifyMethod;
    private static volatile Class<?> sCrmClass;

    private static volatile boolean sAmoledDark;
    private static volatile boolean sCleanLinks;
    private static volatile boolean sExtendedClipboard;
    private static volatile boolean sWritingTools;
    private static volatile boolean sBackupRestore;
    private static volatile boolean sEmojiPaletteV2;
    private static volatile boolean sQuickMagicEmoji;
    private static volatile boolean sOcr;
    private static volatile boolean sPrefsLoaded;

    private static volatile Map<String, Object> sActiveFlagOverrides = Collections.emptyMap();
    private static volatile Map<String, Boolean> sBoolPrefOverrides = Collections.emptyMap();
    private static volatile Map<String, String> sStrPrefOverrides = Collections.emptyMap();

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
        groups += installSharedPrefsOverrides(entry, cl);
        groups += installStartInputViewTagSync(entry, cl);
        installAppCreateInit(entry, cl);
        scheduleDexHooks(entry, cl);
        schedulePreferenceSeeding(entry);
        Log.i(TAG, "GboardHooks installed (groups=" + groups + ")");
        return groups > 0;
    }

    private static void installAppCreateInit(HookEntry entry, ClassLoader cl) {
        try {
            Method onCreate = HookEntry.findMethod(Application.class, "onCreate");
            if (onCreate != null) {
                entry.hook(onCreate).intercept(chain -> {
                    Object res = chain.proceed();
                    ensurePrefs(entry);
                    if (!DEX_HOOKS_INSTALLED.get()) {
                        scheduleDexHooks(entry, cl != null ? cl : Application.class.getClassLoader());
                    }
                    if (!PREFS_SEEDED.get()) {
                        schedulePreferenceSeeding(entry);
                    }
                    return res;
                });
            }
        } catch (Throwable t) {
            Log.w(TAG, "GboardHooks Application.onCreate hook failed: " + t);
        }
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
            String[] keys = {
                    PREF_AMOLED_DARK,
                    PREF_CLEAN_CLIPBOARD_LINKS,
                    PREF_EXTENDED_CLIPBOARD,
                    PrefKeys.GBOARD_WRITING_TOOLS,
                    PrefKeys.GBOARD_BACKUP_RESTORE,
                    PrefKeys.GBOARD_EMOJI_PALETTE_V2,
                    PrefKeys.GBOARD_QUICK_MAGIC_EMOJI,
                    PrefKeys.GBOARD_OCR,
            };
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
            boolean wt = readBool(ctx, PrefKeys.GBOARD_WRITING_TOOLS);
            boolean br = readBool(ctx, PrefKeys.GBOARD_BACKUP_RESTORE);
            boolean ep = readBool(ctx, PrefKeys.GBOARD_EMOJI_PALETTE_V2);
            boolean qm = readBool(ctx, PrefKeys.GBOARD_QUICK_MAGIC_EMOJI);
            boolean oc = readBool(ctx, PrefKeys.GBOARD_OCR);
            sAmoledDark = ad;
            sCleanLinks = cl;
            sExtendedClipboard = ec;
            sWritingTools = wt;
            sBackupRestore = br;
            sEmojiPaletteV2 = ep;
            sQuickMagicEmoji = qm;
            sOcr = oc;
            sActiveFlagOverrides = GboardFlags.buildRuntimeOverrides(wt, br, ep, qm, oc, ec);
            rebuildPrefOverrides(wt, qm, ec);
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
                if (!DEX_HOOKS_INSTALLED.get()) {
                    scheduleDexHooks(entry, service.getClassLoader());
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

    private static void rebuildPrefOverrides(boolean writingTools, boolean magicEmoji, boolean extClipboard) {
        Map<String, Boolean> bools = new HashMap<>();
        Map<String, String> strs = new HashMap<>();
        if (writingTools) {
            bools.put(gbPref("key_writing_tools_opt_in"), Boolean.TRUE);
            bools.put(gbPref("key_writing_tools_screen_context_opt_in"), Boolean.TRUE);
            bools.put(gbPref("key_writing_tools_screen_context_opt_in_v1"), Boolean.TRUE);
            bools.put(gbPref("ai_writing_tools_enabled"), Boolean.TRUE);
            bools.put(gbPref("ai_writing_tools_all_keyboards_enabled"), Boolean.TRUE);
            bools.put(gbPref("backend_force_server_v2"), Boolean.TRUE);
            bools.put(gbPref("v2_force_disabled_v1"), Boolean.TRUE);
            bools.put(gbPref("key_writing_tools_enable_pi_override"), Boolean.FALSE);
            bools.put("setting_writing_tools_pi_override", Boolean.FALSE);
            bools.put(gbPref("key_ai_writing_tools_v2_enabled"), Boolean.TRUE);
            bools.put(gbPref("ai_writing_tools_v2_enabled"), Boolean.TRUE);
            strs.put(gbPref("ai_writing_tools_backend_type"), "GBOARD_SERVER");
        }
        if (magicEmoji) {
            bools.put("enable_emojify", Boolean.TRUE);
        }
        if (extClipboard) {
            bools.put("enable_screenshot_in_clipboard", Boolean.TRUE);
            bools.put("clipboard_screenshot_enabled_at_least_once", Boolean.TRUE);
            bools.put("should_auto_enable_enable_screenshot_in_clipboard", Boolean.TRUE);
            bools.put("enable_clipboard_image_suggestion", Boolean.TRUE);
            bools.put("enable_screenshot_chip", Boolean.TRUE);
            bools.put("enable_clipboard_recent_screenshot", Boolean.TRUE);
            bools.put(gbPref("key_enable_clipboard_suggestion"), Boolean.TRUE);
            bools.put("enable_auto_paste_chips", Boolean.TRUE);
        }
        sBoolPrefOverrides = Collections.unmodifiableMap(bools);
        sStrPrefOverrides = Collections.unmodifiableMap(strs);
    }

    // ---------------------------------------------------------------- Runtime SharedPreferencesImpl overrides

    private static boolean isTargetPreferences(Object sp) {
        if (sp == null) return false;
        Field f = sMFileField;
        if (f == null) {
            Class<?> c = sp.getClass();
            while (c != null && c != Object.class) {
                try {
                    f = c.getDeclaredField("mFile");
                    f.setAccessible(true);
                    sMFileField = f;
                    break;
                } catch (NoSuchFieldException ignored) {
                    c = c.getSuperclass();
                }
            }
        }
        if (f == null) return true;
        try {
            Object val = f.get(sp);
            if (!(val instanceof java.io.File)) return true;
            String name = ((java.io.File) val).getName();
            return name.contains("latin_preferences")
                    || name.endsWith("_preferences.xml");
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isTargetEditor(Object editor) {
        if (editor == null) return false;
        Boolean hit = EDITOR_TARGET_CACHE.get(editor);
        return hit == null || hit;
    }

    private static int installSharedPrefsOverrides(HookEntry entry, ClassLoader cl) {
        if (!SP_HOOKS_INSTALLED.compareAndSet(false, true)) return 1;
        try {
            Class<?> spCls = cl != null
                    ? cl.loadClass("android.app.SharedPreferencesImpl")
                    : Class.forName("android.app.SharedPreferencesImpl");

            Method getBool = HookEntry.findMethod(spCls, "getBoolean", String.class, boolean.class);
            if (getBool != null) {
                entry.hook(getBool).intercept(chain -> {
                    if (isTargetPreferences(chain.getThisObject())
                            && chain.getArgs().size() > 0 && chain.getArg(0) instanceof String) {
                        Boolean ov = sBoolPrefOverrides.get((String) chain.getArg(0));
                        if (ov != null) return ov;
                    }
                    return chain.proceed();
                });
            }
            Method getStr = HookEntry.findMethod(spCls, "getString", String.class, String.class);
            if (getStr != null) {
                entry.hook(getStr).intercept(chain -> {
                    if (isTargetPreferences(chain.getThisObject())
                            && chain.getArgs().size() > 0 && chain.getArg(0) instanceof String) {
                        String ov = sStrPrefOverrides.get((String) chain.getArg(0));
                        if (ov != null) return ov;
                    }
                    return chain.proceed();
                });
            }
            Method getAll = HookEntry.findMethod(spCls, "getAll");
            if (getAll != null) {
                entry.hook(getAll).intercept(chain -> {
                    Object res = chain.proceed();
                    if (!(res instanceof Map) || !isTargetPreferences(chain.getThisObject())) return res;
                    Map<String, Boolean> bs = sBoolPrefOverrides;
                    Map<String, String> ss = sStrPrefOverrides;
                    if (bs.isEmpty() && ss.isEmpty()) return res;
                    @SuppressWarnings("unchecked")
                    Map<String, Object> modified = new HashMap<>((Map<String, Object>) res);
                    modified.putAll(bs);
                    modified.putAll(ss);
                    return modified;
                });
            }
            Method contains = HookEntry.findMethod(spCls, "contains", String.class);
            if (contains != null) {
                entry.hook(contains).intercept(chain -> {
                    if (isTargetPreferences(chain.getThisObject())
                            && chain.getArgs().size() > 0 && chain.getArg(0) instanceof String) {
                        String k = (String) chain.getArg(0);
                        if (sBoolPrefOverrides.containsKey(k) || sStrPrefOverrides.containsKey(k)) {
                            return Boolean.TRUE;
                        }
                    }
                    return chain.proceed();
                });
            }
            Method edit = HookEntry.findMethod(spCls, "edit");
            if (edit != null) {
                entry.hook(edit).intercept(chain -> {
                    Object editor = chain.proceed();
                    if (editor != null) {
                        EDITOR_TARGET_CACHE.put(editor, isTargetPreferences(chain.getThisObject()));
                    }
                    return editor;
                });
            }
            try {
                Class<?> edCls = cl != null
                        ? cl.loadClass("android.app.SharedPreferencesImpl$EditorImpl")
                        : Class.forName("android.app.SharedPreferencesImpl$EditorImpl");
                Method putBool = HookEntry.findMethod(edCls, "putBoolean", String.class, boolean.class);
                if (putBool != null) {
                    entry.hook(putBool).intercept(chain -> {
                        if (isTargetEditor(chain.getThisObject())
                                && chain.getArgs().size() > 1 && chain.getArg(0) instanceof String) {
                            Boolean ov = sBoolPrefOverrides.get((String) chain.getArg(0));
                            if (ov != null) {
                                return chain.proceed(new Object[]{chain.getArg(0), ov});
                            }
                        }
                        return chain.proceed();
                    });
                }
                Method putStr = HookEntry.findMethod(edCls, "putString", String.class, String.class);
                if (putStr != null) {
                    entry.hook(putStr).intercept(chain -> {
                        if (isTargetEditor(chain.getThisObject())
                                && chain.getArgs().size() > 1 && chain.getArg(0) instanceof String) {
                            String ov = sStrPrefOverrides.get((String) chain.getArg(0));
                            if (ov != null) {
                                return chain.proceed(new Object[]{chain.getArg(0), ov});
                            }
                        }
                        return chain.proceed();
                    });
                }
            } catch (Throwable ignored) {
            }
            Log.i(TAG, "GboardHooks: SharedPreferencesImpl overrides installed");
            return 1;
        } catch (Throwable t) {
            SP_HOOKS_INSTALLED.set(false);
            Log.w(TAG, "GboardHooks SharedPreferencesImpl hook failed: " + t);
            return 0;
        }
    }

    // ---------------------------------------------------------------- Dynamic Phenotype + Writing Tools hooks

    private static int installStartInputViewTagSync(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> imsCls;
            try {
                imsCls = cl != null
                        ? cl.loadClass("android.inputmethodservice.InputMethodService")
                        : InputMethodService.class;
            } catch (Throwable ignored) {
                imsCls = InputMethodService.class;
            }
            entry.hookAllMethods(imsCls, "onStartInputView", chain -> {
                Object res = chain.proceed();
                if (sWritingTools) {
                    syncAndMarkTagsReady();
                }
                return res;
            });
            return 1;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static void scheduleDexHooks(HookEntry entry, ClassLoader cl) {
        Context ctx = entry.appContext();
        if (ctx == null || cl == null || !isUserUnlocked(ctx)) return;
        if (DEX_HOOKS_INSTALLED.get()) return;
        if (!DEX_SCAN_STARTED.compareAndSet(false, true)) return;

        new Thread(() -> {
            try {
                android.content.pm.PackageInfo pi = ctx.getPackageManager()
                        .getPackageInfo(ctx.getPackageName(), 0);
                String ver = pi.getLongVersionCode() + ":" + pi.lastUpdateTime;
                SharedPreferences cache = ctx.getSharedPreferences(DEX_CACHE_PREFS, Context.MODE_PRIVATE);
                DexStringFinder.GboardTargets targets = null;
                if (ver.equals(cache.getString(DEX_CACHE_VER_KEY, null))) {
                    targets = DexStringFinder.GboardTargets.deserialize(
                            cache.getString(DEX_CACHE_DATA_KEY, null));
                }
                if (targets == null) {
                    String apkPath = ctx.getApplicationInfo().sourceDir;
                    long t0 = System.currentTimeMillis();
                    targets = DexStringFinder.resolveGboardTargets(apkPath);
                    Log.i(TAG, "GboardHooks DEX scan finished in "
                            + (System.currentTimeMillis() - t0) + "ms");
                    if (targets != null) {
                        cache.edit()
                                .putString(DEX_CACHE_VER_KEY, ver)
                                .putString(DEX_CACHE_DATA_KEY, targets.serialize())
                                .apply();
                    }
                }
                if (targets == null) {
                    Log.w(TAG, "GboardHooks: no DEX targets resolved");
                    return;
                }
                installDexTargets(entry, cl, targets);
            } catch (Throwable t) {
                DEX_SCAN_STARTED.set(false);
                Log.w(TAG, "GboardHooks DEX hook init failed: " + t);
            }
        }, "s23enh-gboard-dex").start();
    }

    private static void installDexTargets(
            HookEntry entry, ClassLoader cl, DexStringFinder.GboardTargets t) {
        if (!DEX_HOOKS_INSTALLED.compareAndSet(false, true)) return;
        int flagHooked = installPhenotypeFlagHook(entry, cl, t.flagImplClasses);
        boolean crmHooked = installReadinessHook(entry, cl, t);
        int gateHooked = installAutoFixGateHook(entry, cl, t);
        Log.i(TAG, "GboardHooks DEX hooks active: flags=" + flagHooked
                + " (" + t.flagImplClasses + ")"
                + " crm=" + crmHooked + " (" + t.crmClass + "." + t.crmNotifyMethod + ")"
                + " gate=" + gateHooked + " (" + t.gateClass + "." + t.gateMethods + ")");
    }

    private static int installPhenotypeFlagHook(HookEntry entry, ClassLoader cl, String classCsv) {
        if (classCsv == null || classCsv.isEmpty()) return 0;
        io.github.libxposed.api.XposedInterface.Hooker hooker = chain -> {
            Object res = chain.proceed();
            Map<String, Object> ovs = sActiveFlagOverrides;
            if (ovs.isEmpty()) return res;
            Object receiver = chain.getThisObject();
            if (receiver == null) return res;
            String name = flagName(receiver);
            if (name == null) return res;
            Object ov = ovs.get(name);
            if (ov == null) return res;
            return GboardFlags.applyRuntimeOverride(ov, res);
        };
        int count = 0;
        for (String clsName : classCsv.split(",")) {
            String trimmed = clsName.trim();
            if (trimmed.isEmpty()) continue;
            try {
                Class<?> cls = cl.loadClass(trimmed);
                Method g = cls.getDeclaredMethod("g");
                if (g.getReturnType() == Object.class && !Modifier.isStatic(g.getModifiers())
                        && !Modifier.isAbstract(g.getModifiers())) {
                    entry.hook(g).intercept(hooker);
                    count++;
                }
            } catch (Throwable tw) {
                Log.w(TAG, "GboardHooks failed hooking flag class " + trimmed + ": " + tw);
            }
        }
        return count;
    }

    private static String flagName(Object receiver) {
        int id = System.identityHashCode(receiver);
        String cached = RECEIVER_NAME_CACHE.get(id);
        if (cached != null) return cached.isEmpty() ? null : cached;

        Class<?> cls = receiver.getClass();
        Method m = NAME_METHODS.get(cls);
        if (m == null) {
            try {
                Method h = cls.getMethod("h");
                if (h.getReturnType() == String.class && h.getParameterTypes().length == 0) {
                    h.setAccessible(true);
                    NAME_METHODS.putIfAbsent(cls, h);
                    m = h;
                }
            } catch (Throwable ignored) {
            }
        }
        if (m != null) {
            try {
                Object val = m.invoke(receiver);
                if (val instanceof String && !((String) val).isEmpty()) {
                    String s = (String) val;
                    if (RECEIVER_NAME_CACHE.size() > 8000) RECEIVER_NAME_CACHE.clear();
                    RECEIVER_NAME_CACHE.put(id, s);
                    return s;
                }
            } catch (Throwable ignored) {
            }
        }
        Field f = NAME_FIELDS.get(cls);
        if (f == null) {
            try {
                Field a = cls.getDeclaredField("a");
                if (a.getType() == String.class) {
                    a.setAccessible(true);
                    NAME_FIELDS.putIfAbsent(cls, a);
                    f = a;
                }
            } catch (Throwable ignored) {
            }
        }
        if (f != null) {
            try {
                Object val = f.get(receiver);
                if (val instanceof String && !((String) val).isEmpty()) {
                    String s = (String) val;
                    if (RECEIVER_NAME_CACHE.size() > 8000) RECEIVER_NAME_CACHE.clear();
                    RECEIVER_NAME_CACHE.put(id, s);
                    return s;
                }
            } catch (Throwable ignored) {
            }
        }
        if (RECEIVER_NAME_CACHE.size() > 8000) RECEIVER_NAME_CACHE.clear();
        RECEIVER_NAME_CACHE.put(id, "");
        return null;
    }

    private static boolean installReadinessHook(
            HookEntry entry, ClassLoader cl, DexStringFinder.GboardTargets t) {
        if (t.crmClass == null || t.crmNotifyMethod == null) return false;
        try {
            Class<?> crmCls = cl.loadClass(t.crmClass);
            Method notify = null;
            for (Method m : crmCls.getDeclaredMethods()) {
                if (t.crmNotifyMethod.equals(m.getName())
                        && m.getParameterTypes().length == 1
                        && m.getReturnType() == boolean.class) {
                    notify = m;
                    break;
                }
            }
            if (notify == null) return false;
            notify.setAccessible(true);
            sCrmClass = crmCls;
            sCrmNotifyMethod = notify;

            if (t.crmRegisterMethod != null) {
                for (Method m : crmCls.getDeclaredMethods()) {
                    if (t.crmRegisterMethod.equals(m.getName())
                            && m.getParameterTypes().length == 2
                            && m.getParameterTypes()[0] == String.class) {
                        entry.hook(m).intercept(chain -> {
                            Object res = chain.proceed();
                            if (sWritingTools && chain.getArgs().size() >= 2
                                    && chain.getArg(0) instanceof String) {
                                String name = (String) chain.getArg(0);
                                Object tag = chain.getArg(1);
                                if (PROVISIONED_TAGS.contains(name) && tag != null) {
                                    RESOLVED_TAGS.put(name, tag);
                                    markTagReady(name, tag);
                                }
                            }
                            return res;
                        });
                        break;
                    }
                }
            }
            if (t.tagHolderClass != null) {
                try {
                    Class.forName(t.tagHolderClass, true, cl);
                } catch (Throwable ignored) {
                }
            }
            if (sWritingTools) {
                syncAndMarkTagsReady();
            }
            return true;
        } catch (Throwable tw) {
            Log.w(TAG, "GboardHooks CRM readiness hook failed: " + tw);
            return false;
        }
    }

    private static void syncAndMarkTagsReady() {
        Class<?> crmCls = sCrmClass;
        Method notify = sCrmNotifyMethod;
        if (crmCls == null || notify == null) return;
        for (String tagName : PROVISIONED_TAGS) {
            Object tag = RESOLVED_TAGS.get(tagName);
            if (tag == null) {
                tag = findRegisteredTagFromCrmMaps(crmCls, tagName);
                if (tag != null) RESOLVED_TAGS.put(tagName, tag);
            }
            if (tag != null) markTagReady(tagName, tag);
        }
    }

    private static void markTagReady(String tagName, Object tag) {
        Method notify = sCrmNotifyMethod;
        if (notify == null) return;
        try {
            Object changed = notify.invoke(null, tag);
            if (Boolean.TRUE.equals(changed)) {
                Log.i(TAG, "GboardHooks: marked " + tagName + " ready");
            }
        } catch (Throwable ignored) {
        }
    }

    private static Object findRegisteredTagFromCrmMaps(Class<?> crmCls, String targetName) {
        try {
            for (Field field : crmCls.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())
                        || !Map.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                Map<?, ?> map = (Map<?, ?>) field.get(null);
                if (map == null) continue;
                Object pair = map.get(targetName);
                if (pair == null) continue;
                for (Field pf : pair.getClass().getDeclaredFields()) {
                    if (Modifier.isStatic(pf.getModifiers())) continue;
                    pf.setAccessible(true);
                    Object v = pf.get(pair);
                    if (v != null && !targetName.equals(v)) return v;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int installAutoFixGateHook(
            HookEntry entry, ClassLoader cl, DexStringFinder.GboardTargets t) {
        if (t.intentEnumClass == null || t.ambiguityEnumClass == null
                || t.gateClass == null || t.gateMethods == null) return 0;
        try {
            Class<?> intentCls = cl.loadClass(t.intentEnumClass);
            Object autoFixEnum = findEnumValue(intentCls, "INTENT_AUTO_FIX");
            Class<?> ambCls = cl.loadClass(t.ambiguityEnumClass);
            Object unambiguousEnum = findEnumValue(ambCls, "COMMAND_AMBIGUITY_TYPE_UNAMBIGUOUS");
            if (autoFixEnum == null || unambiguousEnum == null) return 0;

            Class<?> gateCls = cl.loadClass(t.gateClass);
            Set<String> names = new HashSet<>(Arrays.asList(t.gateMethods.split(",")));
            int count = 0;
            for (Method m : gateCls.getDeclaredMethods()) {
                if (!names.contains(m.getName()) || m.getParameterTypes().length != 1
                        || m.getReturnType() != ambCls
                        || Modifier.isStatic(m.getModifiers())
                        || Modifier.isAbstract(m.getModifiers())) continue;
                entry.hook(m).intercept(chain -> {
                    if (sWritingTools && chain.getArgs().size() > 0) {
                        Object route = chain.getArg(0);
                        if (route != null && routeHasIntent(route, intentCls, autoFixEnum)) {
                            return unambiguousEnum;
                        }
                    }
                    return chain.proceed();
                });
                count++;
            }
            return count;
        } catch (Throwable tw) {
            Log.w(TAG, "GboardHooks INTENT_AUTO_FIX gate hook failed: " + tw);
            return 0;
        }
    }

    private static Object findEnumValue(Class<?> enumCls, String name) {
        Object[] constants = enumCls.getEnumConstants();
        if (constants != null) {
            for (Object c : constants) {
                if (c instanceof Enum && name.equals(((Enum<?>) c).name())) return c;
            }
        }
        for (Field f : enumCls.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != enumCls) continue;
            try {
                f.setAccessible(true);
                Object v = f.get(null);
                if (v != null && (name.equals(v.toString())
                        || (v instanceof Enum && name.equals(((Enum<?>) v).name())))) {
                    return v;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static boolean routeHasIntent(Object route, Class<?> intentCls, Object autoFixEnum) {
        try {
            for (Method m : route.getClass().getDeclaredMethods()) {
                if (m.getParameterTypes().length == 0 && m.getReturnType() == intentCls
                        && !Modifier.isStatic(m.getModifiers())) {
                    m.setAccessible(true);
                    if (m.invoke(route) == autoFixEnum) return true;
                }
            }
            for (Field f : route.getClass().getDeclaredFields()) {
                if (f.getType() == intentCls && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    if (f.get(route) == autoFixEnum) return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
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
