package com.s23.enhancements;

/**
 * Gboard's Rambler dictation (Gemini voice typing that drops filler words and takes spoken edits),
 * which Google turns on only for the Pixel 10 and 11. Gboard reads its flags in this order: hermetic
 * override, its own local override store ({@code shared_prefs/flag_override.xml}, the in-app flag
 * editor's), then the server's values — so a value there wins.
 *
 * <p>The flag set is PixelBoard's ({@code GboardRambler1803StockPolicy}). Writing the file needs
 * root, and Gboard is force-stopped so it picks the overrides up.
 */
public final class GboardRambler {

    public static final String PACKAGE = "com.google.android.inputmethod.latin";

    static final String[] TRUE_FLAGS = {
            "enable_agentic_dictation", "config_agentic_dictation", "enable_jetson_in_toolbar",
            "filter_rambler_contributed_input_view_session",
            "enable_rambler_al_toolbar_overflow_menu", "enable_hide_rambler_al_idling_state",
            "rambler_motion_with_gradient_color", "agentic_dictation_spot_light2",
            "agentic_dictation_new_gi_motion", "enable_jetson_s3_quota_experiment_override",
            "agentic_dictation_disable_pre_session_quota_check",
            "enable_pcm_audio_caching_for_offline_fallback", "show_rambler_dict_settings",
    };
    static final String[] FALSE_FLAGS = {
            "enable_rambler_al_toolbar",
            "agentic_dictation_enable_proactive_parallel_asr",
            "agentic_dictation_enable_seamless_fallback",
    };
    static final String LONG_FLAG = "ad_activation_type";
    static final int LONG_VALUE = 2;

    /** The override entries Gboard should end up with, one XML element per line. */
    public static String entries() {
        StringBuilder sb = new StringBuilder();
        for (String flag : TRUE_FLAGS) sb.append(booleanEntry(flag, true));
        for (String flag : FALSE_FLAGS) sb.append(booleanEntry(flag, false));
        sb.append("    <long name=\"").append(LONG_FLAG).append("\" value=\"")
                .append(LONG_VALUE).append("\" />\n");
        return sb.toString();
    }

    private static String booleanEntry(String flag, boolean value) {
        return "    <boolean name=\"" + flag + "\" value=\"" + value + "\" />\n";
    }

    /** ERE matching the override entries this class owns, so they can be replaced or removed. */
    public static String namePattern() {
        StringBuilder sb = new StringBuilder("name=\"(");
        String sep = "";
        for (String flag : TRUE_FLAGS) {
            sb.append(sep).append(flag);
            sep = "|";
        }
        for (String flag : FALSE_FLAGS) {
            sb.append(sep).append(flag);
            sep = "|";
        }
        return sb.append(")|<long name=\"").append(LONG_FLAG).append("\"").toString();
    }

    /**
     * Root script that merges the overrides into Gboard's flag store. It is fed to {@code sh -s}
     * over stdin so nothing has to be readable from the app's private storage.
     *
     * <p>Exit codes: 0 done, 3 Gboard storage not readable yet, 4 unknown file layout.
     */
    public static String script(boolean enable) {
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
                entries().trim(),
                "S23ENTRIES",
                "if [ ! -s \"$OVR\" ]; then : > \"$TMP\"",
                "elif grep -q '<map>' \"$OVR\"; then grep -vE '" + namePattern() + "' \"$OVR\" | grep -v '</map>' > \"$TMP\"",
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
