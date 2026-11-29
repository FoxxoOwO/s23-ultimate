package com.s23.enhancements;

/** Resolution indices used by Samsung Camera's "back_camera_resolution" preference. */
public final class CameraResolutionGate {

    public static final int RES_12MP = 108;
    public static final int RES_50MP = 134;
    public static final int RES_200MP = 145;

    private CameraResolutionGate() {
    }

    /** Samsung stores the value either as a String or as a Number. */
    public static boolean hasResolutionValue(Object raw, int expected) {
        if (raw instanceof Number) return ((Number) raw).intValue() == expected;
        if (raw instanceof String) {
            try {
                return Integer.parseInt(((String) raw).trim()) == expected;
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }
}
