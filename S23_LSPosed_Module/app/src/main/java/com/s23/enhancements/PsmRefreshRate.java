package com.s23.enhancements;

/** Pure mapping for the power-saving refresh-rate pref (no Android dependencies). */
public final class PsmRefreshRate {

    /** The panel has no 90 Hz mode; 96 Hz is the closest one. */
    public static final int PANEL_RATE_FOR_90 = 96;

    private PsmRefreshRate() {
    }

    /** Maps the stored pref to the panel rate; 0 means Samsung's stock 60 Hz cap. */
    public static int effectiveRate(int pref) {
        if (pref == 90) return PANEL_RATE_FOR_90;
        return (pref == PANEL_RATE_FOR_90 || pref == 120) ? pref : 0;
    }
}
