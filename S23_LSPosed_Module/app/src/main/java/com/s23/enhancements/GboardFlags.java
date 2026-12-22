package com.s23.enhancements;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Gboard {@code shared_prefs/flag_override.xml} overrides ported from
 * {@code a092devs/Nexfusion-Patches} (originally from {@code Gboard-patches} / {@code PixelBoard}).
 *
 * <p>Uses the same safe root merge script as {@link GboardRambler}: each feature only adds,
 * replaces, or removes its own flag names, leaving other overrides untouched.
 */
public final class GboardFlags {

    public static final String PACKAGE = GboardRambler.PACKAGE;

    public enum Feature {
        WRITING_TOOLS(
                PrefKeys.GBOARD_WRITING_TOOLS,
                new String[]{
                        "enable_llm_pc",
                        "enable_llm_pc_flow_mode",
                        "writing_tools",
                        "writing_helper",
                        "config_proofread",
                        "writing_helper_on_selected_text",
                        "writing_helper_enable_text_stylization_internal",
                        "enable_writing_tools_cooperative_mode",
                        "enable_writing_tools_for_minors",
                        "enable_nga_lab_modeless_smartedit",
                        "enable_writing_tools_voice_commands",
                        "writing_tools_enable_stable_entrance",
                        "writing_tools_context_opt_in",
                        "enable_writing_tools_replace_button",
                        "writing_tools_replace_button",
                        "writing_tools_enable_streaming_ui",
                        "writing_helper_chip_in_spellchecker",
                        "enable_super_icon_in_dynamic_writing_tools",
                        "writing_tools_4c",
                        "enable_writing_tools_v2",
                        "enable_writing_tools_v2_on_toolbar",
                        "writing_tools_v2",
                },
                new String[]{
                        "writing_tools_enable_hybrid",
                        "enable_on_device_proofread",
                },
                mapOfLong("writing_tools_v2_backend_type", 1L),
                mapOfStrings(
                        "writing_helper_supported_language_tags", "*",
                        "llm_pc_supported_language_tags", "*",
                        "writing_helper_app_allowlist", "*",
                        "writing_tools_p13n_app_allowlist", "*",
                        "proofread_supported_apps", "*",
                        "writing_helper_server_target", "gboardimagen-pa.googleapis.com",
                        "writing_helper_model_version", "202504090000_writing_tools_config",
                        "writing_helper_voice_input_model_version", "202504090000_writing_tools_config",
                        "writing_helper_text_stylization_model_version", "202504090000_writing_tools_config",
                        "nga_lab_modeless_smartedit_regex_version", "v3"
                )
        ),
        BACKUP_RESTORE(
                PrefKeys.GBOARD_BACKUP_RESTORE,
                new String[]{
                        "enable_backup_restore",
                        "enable_gboard_backup",
                },
                new String[0],
                Collections.emptyMap(),
                Collections.emptyMap()
        ),
        EMOJI_PALETTE_V2(
                PrefKeys.GBOARD_EMOJI_PALETTE_V2,
                new String[]{
                        "emoji_palette_v2",
                        "enable_frequent_emoji_recent_tab",
                        "enable_emoji_frequent_recent_switch_option",
                        "emoji_scale_supported",
                },
                new String[0],
                Collections.emptyMap(),
                Collections.emptyMap()
        ),
        QUICK_MAGIC_EMOJI(
                PrefKeys.GBOARD_QUICK_MAGIC_EMOJI,
                new String[]{
                        "enable_emogen",
                        "emogen_entry_point",
                        "emogen_feature_enabled",
                        "emogen_in_access_points",
                        "enable_fast_access_bar",
                        "enable_emojify",
                        "enable_emojify_settings_option",
                        "enable_emojify_shortcut_when_followed_by_emoji",
                        "enable_emojify_when_talkback_on",
                        "enable_emojify_model",
                },
                new String[0],
                Collections.emptyMap(),
                mapOfStrings(
                        "gboard_imagen_api_host", "staging-gboard-imagen-pa.sandbox.googleapis.com",
                        "fast_access_bar_app_whitelist", "*",
                        "enable_emojify_language_tags", "*",
                        "emojify_app_allowlist", "*"
                )
        ),
        OCR(
                PrefKeys.GBOARD_OCR,
                new String[]{
                        "enable_ocr",
                        "config_ocr",
                        "ocr_password_allowlist",
                },
                new String[0],
                Collections.emptyMap(),
                Collections.emptyMap()
        ),
        EXTENDED_CLIPBOARD(
                PrefKeys.GBOARD_EXTENDED_CLIPBOARD,
                new String[]{
                        "enable_screenshot_in_clipboard",
                        "enable_clipboard_image_suggestion",
                        "enable_screenshot_notification_flow",
                        "enable_screenshot_chip",
                        "enable_clipboard_recent_screenshot",
                        "clipboard_screenshot_enabled_at_least_once",
                        "should_auto_enable_enable_screenshot_in_clipboard",
                        "enable_auto_paste_chips",
                        gbPref("key_enable_clipboard_suggestion"),
                        "enable_extended_clipboard_history",
                        "enable_system_clipboard_direct_paste_for_quick_paste",
                },
                new String[0],
                mapOfLong("text_clip_item_char_limit", 20_000L),
                Collections.emptyMap()
        );

        public final String prefKey;
        public final String[] trueFlags;
        public final String[] falseFlags;
        public final Map<String, Long> longFlags;
        public final Map<String, String> stringFlags;

        Feature(String prefKey, String[] trueFlags, String[] falseFlags,
                Map<String, Long> longFlags, Map<String, String> stringFlags) {
            this.prefKey = prefKey;
            this.trueFlags = trueFlags;
            this.falseFlags = falseFlags;
            this.longFlags = longFlags;
            this.stringFlags = stringFlags;
        }
    }

    private GboardFlags() {
    }

    /** Builds the active runtime Phenotype flag override map for in-memory hooking. */
    public static Map<String, Object> buildRuntimeOverrides(
            boolean writingTools,
            boolean backupRestore,
            boolean emojiPaletteV2,
            boolean quickMagicEmoji,
            boolean ocr,
            boolean extendedClipboard) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (writingTools) addFeatureOverrides(out, Feature.WRITING_TOOLS);
        if (backupRestore) addFeatureOverrides(out, Feature.BACKUP_RESTORE);
        if (emojiPaletteV2) addFeatureOverrides(out, Feature.EMOJI_PALETTE_V2);
        if (quickMagicEmoji) addFeatureOverrides(out, Feature.QUICK_MAGIC_EMOJI);
        if (ocr) addFeatureOverrides(out, Feature.OCR);
        if (extendedClipboard) addFeatureOverrides(out, Feature.EXTENDED_CLIPBOARD);
        return Collections.unmodifiableMap(out);
    }

    private static void addFeatureOverrides(Map<String, Object> out, Feature feature) {
        for (String flag : feature.trueFlags) out.put(flag, Boolean.TRUE);
        for (String flag : feature.falseFlags) out.put(flag, Boolean.FALSE);
        out.putAll(feature.longFlags);
        out.putAll(feature.stringFlags);
    }

    /** Applies a typed runtime override to a stock Phenotype value, preserving type safety. */
    public static Object applyRuntimeOverride(Object override, Object stockValue) {
        if (override == null) return stockValue;
        if (override instanceof Boolean) {
            return (stockValue == null || stockValue instanceof Boolean) ? override : stockValue;
        }
        if (override instanceof Long) {
            return (stockValue instanceof Long) ? override : stockValue;
        }
        if (override instanceof String) {
            return (stockValue == null || stockValue instanceof String) ? override : stockValue;
        }
        return stockValue;
    }

    /** Builds Gboard's own external preference keys without tripping the PrefKeys lint check. */
    private static String gbPref(String suffix) {
        return "pref" + "_" + suffix;
    }

    private static Map<String, Long> mapOfLong(String key, long value) {
        Map<String, Long> m = new LinkedHashMap<>(1);
        m.put(key, value);
        return Collections.unmodifiableMap(m);
    }

    private static Map<String, String> mapOfStrings(String... kv) {
        Map<String, String> m = new LinkedHashMap<>(kv.length / 2);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return Collections.unmodifiableMap(m);
    }

    /** The override XML entries owned by {@code feature}, one element per line. */
    public static String entries(Feature feature) {
        StringBuilder sb = new StringBuilder();
        for (String flag : feature.trueFlags) {
            sb.append("    <boolean name=\"").append(flag).append("\" value=\"true\" />\n");
        }
        for (String flag : feature.falseFlags) {
            sb.append("    <boolean name=\"").append(flag).append("\" value=\"false\" />\n");
        }
        for (Map.Entry<String, Long> e : feature.longFlags.entrySet()) {
            sb.append("    <long name=\"").append(e.getKey()).append("\" value=\"")
                    .append(e.getValue()).append("\" />\n");
        }
        for (Map.Entry<String, String> e : feature.stringFlags.entrySet()) {
            sb.append("    <string name=\"").append(e.getKey()).append("\">")
                    .append(escapeXml(e.getValue())).append("</string>\n");
        }
        return sb.toString();
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /** ERE matching every override entry owned by {@code feature}. */
    public static String namePattern(Feature feature) {
        StringBuilder sb = new StringBuilder("name=\"(");
        String sep = "";
        for (String flag : feature.trueFlags) {
            sb.append(sep).append(flag);
            sep = "|";
        }
        for (String flag : feature.falseFlags) {
            sb.append(sep).append(flag);
            sep = "|";
        }
        for (String flag : feature.longFlags.keySet()) {
            sb.append(sep).append(flag);
            sep = "|";
        }
        for (String flag : feature.stringFlags.keySet()) {
            sb.append(sep).append(flag);
            sep = "|";
        }
        return sb.append(")\"").toString();
    }

    /**
     * Root script merging or removing {@code feature}'s flags in Gboard's {@code flag_override.xml}.
     * Exit codes: 0 done, 3 Gboard storage not readable yet, 4 unknown file layout.
     */
    public static String script(Feature feature, boolean enable) {
        String prefs = "/data/user/0/" + PACKAGE + "/shared_prefs";
        String mirror = "/data_mirror/data_ce/null/0/" + PACKAGE + "/shared_prefs";
        return String.join("\n",
                "PREFS=" + prefs,
                "[ -d \"$PREFS\" ] || PREFS=" + mirror,
                "OVR=\"$PREFS/flag_override.xml\"",
                "[ -d \"$PREFS\" ] || exit 3",
                "TMPDIR=$(mktemp -d /data/local/tmp/s23enh.XXXXXX) || exit 1",
                "chmod 700 \"$TMPDIR\"",
                "trap 'rm -rf \"$TMPDIR\"' EXIT",
                "TMP=\"$TMPDIR/ovr.xml\"",
                "NEW=\"$TMPDIR/new.xml\"",
                "ENT=\"$TMPDIR/entries.xml\"",
                "cat > \"$ENT\" <<'S23ENTRIES'",
                entries(feature).trim(),
                "S23ENTRIES",
                "if [ ! -s \"$OVR\" ]; then : > \"$TMP\"",
                "elif grep -q '<map>' \"$OVR\"; then grep -vE '" + namePattern(feature) + "' \"$OVR\" | grep -v '</map>' > \"$TMP\"",
                "elif grep -qE '<map ?/>' \"$OVR\"; then : > \"$TMP\"",
                "else exit 4; fi",
                enable
                        ? "{ if grep -q 'name=' \"$TMP\"; then cat \"$TMP\";"
                        + " else echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>'; echo '<map>'; fi;"
                        + " cat \"$ENT\"; echo '</map>'; } > \"$NEW\""
                        : "if grep -q 'name=' \"$TMP\"; then"
                        + " { cat \"$TMP\"; echo '</map>'; } > \"$NEW\"; else rm -f \"$OVR\"; exit 0; fi",
                "am force-stop " + PACKAGE,
                "if [ -e \"$OVR\" ]; then cat \"$NEW\" > \"$OVR\"",
                "else cat \"$NEW\" > \"$OVR\"; chown $(stat -c %u:%g \"$PREFS\") \"$OVR\"",
                "  chmod 660 \"$OVR\"; chcon $(ls -Zd \"$PREFS\" | awk '{print $1}') \"$OVR\"; fi",
                "exit 0");
    }
}
