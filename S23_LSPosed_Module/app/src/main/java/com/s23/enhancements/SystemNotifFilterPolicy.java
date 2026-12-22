package com.s23.enhancements;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure filtering rules for hiding noisy persistent system notifications (USB debugging,
 * background foreground-service alerts, charging/power-sharing notices, VPN status, keyboard switcher).
 */
public final class SystemNotifFilterPolicy {

    public static final String PREF_TYPES = PrefKeys.NOTIF_HIDE_SYSTEM_TYPES;

    public static final String CAT_ADB = "adb";
    public static final String CAT_BG_APPS = "bg_apps";
    public static final String CAT_CHARGING = "charging";
    public static final String CAT_VPN = "vpn";
    public static final String CAT_KEYBOARD = "keyboard";

    public static final String[] ALL_CATEGORIES = {
            CAT_ADB, CAT_BG_APPS, CAT_CHARGING, CAT_VPN, CAT_KEYBOARD
    };

    private static final Set<String> VALID_CATEGORIES = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(ALL_CATEGORIES)));
    private static final Pattern ADB_WORD = Pattern.compile("(?<![a-z0-9])adb(?![a-z0-9])");

    private SystemNotifFilterPolicy() {
    }

    public static Set<String> parseCategories(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> out = new LinkedHashSet<>();
        for (String part : csv.split(",")) {
            String key = part.trim();
            if (VALID_CATEGORIES.contains(key)) {
                out.add(key);
            }
        }
        return out;
    }

    public static String formatCategories(Set<String> categories) {
        if (categories == null || categories.isEmpty()) return "";
        List<String> sorted = new ArrayList<>();
        for (String c : ALL_CATEGORIES) {
            if (categories.contains(c)) sorted.add(c);
        }
        return String.join(",", sorted);
    }

    public static boolean shouldSuppress(
            Set<String> enabled,
            String pkg,
            String tag,
            String channelId,
            String title,
            String text) {
        if (enabled == null || enabled.isEmpty()) return false;
        if (!"android".equals(pkg) && !"com.android.systemui".equals(pkg)) return false;

        String ch = channelId == null ? "" : channelId;
        String tg = tag == null ? "" : tag;
        String hay = ((title == null ? "" : title) + "\n" + (text == null ? "" : text) + "\n" + tg)
                .toLowerCase(Locale.ROOT);

        if (enabled.contains(CAT_ADB) && "android".equals(pkg)) {
            if ("DEVELOPER".equals(ch) || "DEVELOPER_IMPORTANT".equals(ch)
                    || hay.contains("usb debugging")
                    || hay.contains("wireless debugging")
                    || hay.contains("lad\u011bn\u00ed")
                    || ADB_WORD.matcher(hay).find()) {
                return true;
            }
        }
        if (enabled.contains(CAT_BG_APPS) && "android".equals(pkg) && "FOREGROUND_SERVICE".equals(ch)) {
            return true;
        }
        if (enabled.contains(CAT_CHARGING)) {
            if ("BAT".equals(ch) || "CHR".equals(ch) || "USB".equals(ch)
                    || "POWERSHARING".equalsIgnoreCase(tg)
                    || hay.contains("power sharing")
                    || hay.contains("sd\u00edlen\u00ed energie")
                    || hay.contains("slow charging")
                    || hay.contains("pomal\u00e9 nab\u00edjen\u00ed")
                    || hay.contains("cable charging")) {
                return true;
            }
        }
        if (enabled.contains(CAT_VPN)) {
            if ("VPN".equals(ch) || tg.toLowerCase(Locale.ROOT).contains("vpn")) {
                return true;
            }
        }
        if (enabled.contains(CAT_KEYBOARD) && "android".equals(pkg)) {
            if ("VIRTUAL_KEYBOARD".equals(ch) || "select_input_method".equals(tg)) {
                return true;
            }
        }
        return false;
    }
}
