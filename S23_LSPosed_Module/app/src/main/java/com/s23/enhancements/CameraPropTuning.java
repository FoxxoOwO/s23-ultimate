package com.s23.enhancements;

import android.util.Log;

/**
 * Phase 2 camera tuning: Samsung/Qualcomm vendor system properties read by the
 * camera HAL (SwIsp ATC/DATC/Tone, UniPlugin AI denoiser, LocalTM, Personal).
 *
 * A/B on device (2026-12-26, 12 MP Photo): setting the properties live had no
 * measurable effect; they only took effect after restarting the camera provider
 * (sec-camera-provider). ATC and Tone bypass flattened the tone curve slightly
 * (gradient energy 5.94-6.00 vs 6.42 stock, lower contrast stddev). The AI
 * denoiser bypass, DATC, LocalTM AI off, Personal AIS off and AIStrength=0 had
 * no measurable effect in daylight Photo mode, but may matter in low light /
 * other modes, so they stay available as experimental toggles.
 *
 * persist.* properties survive reboot; vendor.camera.aidenoiser.bypass does
 * not, so MainActivity reapplies on open when any toggle is on (without
 * restarting the provider then - the property is in place for the next
 * camera start).
 */
public final class CameraPropTuning {

    private static final String TAG = "S23Enhancer";

    static final String[] PROPS = {
            "vendor.camera.aidenoiser.bypass",
            "persist.vendor.camera.camx.atc.bypass",
            "persist.vendor.camera.camx.datc.bypass",
            "persist.vendor.camera.camx.tone.bypass",
            "persist.log.tag.CAMERA_LTM_AI_OPMODE",
            "persist.vendor.personal_ais_off",
            "persist.vendor.camera.isp.AIStrength",
    };

    /** Value written when the matching toggle is on; off deletes the property. */
    static final String[] ON_VALUES = {"1", "1", "1", "1", "0", "1", "0"};

    private CameraPropTuning() {
    }

    static String buildScript(boolean[] enabled, boolean restartProvider) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < PROPS.length; i++) {
            if (enabled != null && i < enabled.length && enabled[i]) {
                sb.append("setprop ").append(PROPS[i]).append(' ').append(ON_VALUES[i]).append("; ");
            } else {
                sb.append("/data/adb/ksu/bin/resetprop -p -d ").append(PROPS[i])
                        .append(" 2>/dev/null || resetprop -p -d ").append(PROPS[i])
                        .append(" 2>/dev/null; ");
            }
        }
        if (restartProvider) {
            sb.append("am force-stop com.sec.android.app.camera; ");
            sb.append("setprop ctl.restart sec-camera-provider; ");
        }
        sb.append("true");
        return sb.toString();
    }

    /** Applies the toggles via root. Blocking; call off the UI thread. */
    public static boolean apply(boolean[] enabled, boolean restartProvider) {
        try {
            int rc = ShellExec.runSu(buildScript(enabled, restartProvider));
            Log.i(TAG, "Camera prop tuning apply restart=" + restartProvider + " rc=" + rc);
            return rc == 0;
        } catch (Throwable t) {
            Log.w(TAG, "Camera prop tuning apply failed: " + t.getMessage());
            return false;
        }
    }
}
