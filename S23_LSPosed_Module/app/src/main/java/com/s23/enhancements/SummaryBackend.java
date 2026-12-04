package com.s23.enhancements;

import android.content.Context;
import android.provider.Settings;

/** Shared summary backend selection (Samsung Notes/SCS, Bixby, or the local 200M model). */
public final class SummaryBackend {

    public static final String PREF = PrefKeys.SUMMARY_BACKEND;
    public static final String GLOBAL_KEY = "s23enh_" + PREF;

    public static final String SAMSUNG = "samsung";
    public static final String BIXBY = "bixby";
    public static final String LOCAL = "local";
    public static final String AI_API = "ai_api";

    public static final String[] VALUES = {SAMSUNG, BIXBY, LOCAL, AI_API};

    private SummaryBackend() {
    }

    public static String current(Context ctx) {
        if (ctx == null) return SAMSUNG;
        try {
            String v = Settings.Global.getString(ctx.getContentResolver(), GLOBAL_KEY);
            if (v == null || v.isEmpty()) return SAMSUNG;
            return v;
        } catch (Throwable ignored) {
            return SAMSUNG;
        }
    }

    public static boolean is(Context ctx, String backend) {
        return backend.equals(current(ctx));
    }
}
