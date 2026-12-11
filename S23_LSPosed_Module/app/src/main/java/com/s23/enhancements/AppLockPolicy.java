package com.s23.enhancements;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java state machine and preference helpers for App Lock.
 *
 * Supports two re-lock modes:
 * - {@link #MODE_UNTIL_SCREEN_OFF}: keep an unlocked app accessible until the screen locks.
 * - {@link #MODE_ON_LEAVE}: re-lock as soon as the user navigates away to another non-transient app.
 */
public final class AppLockPolicy {

    public static final String PREF_ENABLED = PrefKeys.APPLOCK_ENABLED;
    public static final String PREF_MODE = PrefKeys.APPLOCK_MODE;
    public static final String PREF_PACKAGES = PrefKeys.APPLOCK_PACKAGES;

    public static final int MODE_UNTIL_SCREEN_OFF = 0;
    public static final int MODE_ON_LEAVE = 1;

    public static final String ACTION_UNLOCKED = "com.s23.enhancements.APP_LOCK_UNLOCKED";
    public static final String EXTRA_TARGET_PACKAGE = "target_package";
    public static final String EXTRA_NONCE = "nonce";
    public static final String EXTRA_REMOVE_LOCK = "remove_lock";

    static final String SELF_PACKAGE = "com.s23.enhancements";
    private static final long PROMPT_DEBOUNCE_MS = 1500L;

    /** How long a minted remove-lock nonce stays valid. */
    public static final long REMOVE_NONCE_TTL_MS = 60_000L;

    // Pending remove-lock nonces, minted by the provider for the launcher hook and
    // consumed by AppLockActivity in this (the module app's) process. Any registered
    // nonce is single-use; entries expire after REMOVE_NONCE_TTL_MS.
    private static final Map<String, RemoveNonce> REMOVE_NONCES = new ConcurrentHashMap<>();

    private static final class RemoveNonce {
        final String pkg;
        final long expiresAtMs;

        RemoveNonce(String pkg, long expiresAtMs) {
            this.pkg = pkg;
            this.expiresAtMs = expiresAtMs;
        }
    }

    /** Mint a single-use nonce that allows one remove-lock prompt for {@code pkg}. */
    public static String mintRemoveNonce(String pkg) {
        return mintRemoveNonce(pkg, System.currentTimeMillis());
    }

    static String mintRemoveNonce(String pkg, long nowMs) {
        if (!canLockPackage(pkg)) return null;
        purgeRemoveNonces(nowMs);
        String nonce = UUID.randomUUID().toString();
        REMOVE_NONCES.put(nonce, new RemoveNonce(pkg, nowMs + REMOVE_NONCE_TTL_MS));
        return nonce;
    }

    /** Consume a remove-lock nonce; true only the first time, for the right package. */
    public static boolean consumeRemoveNonce(String pkg, String nonce) {
        return consumeRemoveNonce(pkg, nonce, System.currentTimeMillis());
    }

    static boolean consumeRemoveNonce(String pkg, String nonce, long nowMs) {
        if (pkg == null || nonce == null || nonce.isEmpty()) return false;
        RemoveNonce entry = REMOVE_NONCES.remove(nonce);
        if (entry == null) return false;
        return entry.expiresAtMs >= nowMs && pkg.equals(entry.pkg);
    }

    private static void purgeRemoveNonces(long nowMs) {
        REMOVE_NONCES.entrySet().removeIf(e -> e.getValue().expiresAtMs < nowMs);
    }

    private static final Set<String> TRANSIENT_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    SELF_PACKAGE,
                    "com.android.systemui",
                    "android",
                    "com.samsung.android.biometrics.app.setting",
                    "com.android.permissioncontroller",
                    "com.google.android.permissioncontroller",
                    "com.android.packageinstaller",
                    "com.samsung.android.packageinstaller",
                    "com.android.intentresolver"
            )));

    private boolean mEnabled;
    private int mMode = MODE_UNTIL_SCREEN_OFF;
    private Set<String> mLockedPackages = Collections.emptySet();
    private final Set<String> mUnlockedPackages = new HashSet<>();
    private String mActivePackage;
    private String mPendingPackage;
    private String mPendingNonce;
    private long mLastPromptMs;

    public static Set<String> parsePackages(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<>();
        for (String part : csv.split(",")) {
            String pkg = part.trim();
            if (!pkg.isEmpty() && !SELF_PACKAGE.equals(pkg)) {
                out.add(pkg);
            }
        }
        return out;
    }

    public static boolean isTransientPackage(String pkg) {
        return pkg != null && TRANSIENT_PACKAGES.contains(pkg);
    }

    public static boolean canLockPackage(String pkg) {
        if (pkg == null) return false;
        String trimmed = pkg.trim();
        return !trimmed.isEmpty()
                && !SELF_PACKAGE.equals(trimmed)
                && !isTransientPackage(trimmed);
    }

    public static String formatPackages(Set<String> packages) {
        if (packages == null || packages.isEmpty()) return "";
        List<String> sorted = new ArrayList<>();
        for (String pkg : packages) {
            if (canLockPackage(pkg)) {
                sorted.add(pkg.trim());
            }
        }
        if (sorted.isEmpty()) return "";
        Collections.sort(sorted);
        return String.join(",", sorted);
    }

    public static String addPackage(String csv, String pkg) {
        Set<String> updated = new HashSet<>(parsePackages(csv));
        if (canLockPackage(pkg)) {
            updated.add(pkg.trim());
        }
        return formatPackages(updated);
    }

    public static String removePackage(String csv, String pkg) {
        Set<String> updated = new HashSet<>(parsePackages(csv));
        if (pkg != null) {
            updated.remove(pkg.trim());
        }
        return formatPackages(updated);
    }

    public synchronized void updateConfig(boolean enabled, int mode, Set<String> locked) {
        mEnabled = enabled;
        mMode = (mode == MODE_ON_LEAVE) ? MODE_ON_LEAVE : MODE_UNTIL_SCREEN_OFF;
        mLockedPackages = locked == null ? Collections.emptySet() : new HashSet<>(locked);
        if (!mEnabled) {
            mUnlockedPackages.clear();
            mActivePackage = null;
            mPendingPackage = null;
            mPendingNonce = null;
        } else {
            mUnlockedPackages.retainAll(mLockedPackages);
        }
    }

    /**
     * Evaluates a foreground package transition.
     *
     * @return a fresh one-time nonce if the lock screen must be shown for {@code pkg}, or null
     */
    public synchronized String onForegroundPackage(String pkg, long nowMs) {
        if (!mEnabled || pkg == null || pkg.isEmpty() || isTransientPackage(pkg)) {
            return null;
        }
        if (!pkg.equals(mPendingPackage)) {
            mPendingPackage = null;
            mPendingNonce = null;
        }
        if (mMode == MODE_ON_LEAVE && mActivePackage != null && !pkg.equals(mActivePackage)) {
            mUnlockedPackages.remove(mActivePackage);
        }
        mActivePackage = pkg;
        if (!mLockedPackages.contains(pkg) || mUnlockedPackages.contains(pkg)) {
            return null;
        }
        if (pkg.equals(mPendingPackage) && nowMs - mLastPromptMs < PROMPT_DEBOUNCE_MS) {
            return null;
        }
        String nonce = UUID.randomUUID().toString();
        mPendingPackage = pkg;
        mPendingNonce = nonce;
        mLastPromptMs = nowMs;
        return nonce;
    }

    public synchronized boolean onUnlocked(String pkg, String nonce) {
        if (pkg == null || nonce == null) return false;
        if (!pkg.equals(mPendingPackage) || !nonce.equals(mPendingNonce)) {
            return false;
        }
        mPendingPackage = null;
        mPendingNonce = null;
        mUnlockedPackages.add(pkg);
        mActivePackage = pkg;
        return true;
    }

    public synchronized void onScreenOff() {
        mUnlockedPackages.clear();
        mActivePackage = null;
        mPendingPackage = null;
        mPendingNonce = null;
    }
}
