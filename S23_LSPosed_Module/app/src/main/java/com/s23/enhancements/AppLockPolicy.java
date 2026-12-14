package com.s23.enhancements;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java state machine and preference helpers for App Lock.
 *
 * Supports three re-lock modes:
 * - {@link #MODE_UNTIL_SCREEN_OFF}: keep an unlocked app accessible until the screen locks.
 * - {@link #MODE_ON_LEAVE}: re-lock as soon as the user navigates away to another non-transient app.
 * - {@link #MODE_TIMEOUT}: re-lock after leaving an unlocked app once {@link #PREF_TIMEOUT_MINUTES} elapses.
 */
public final class AppLockPolicy {

    public static final String PREF_ENABLED = PrefKeys.APPLOCK_ENABLED;
    public static final String PREF_HIDE_RECENTS = PrefKeys.APPLOCK_HIDE_RECENTS;
    public static final String PREF_MODE = PrefKeys.APPLOCK_MODE;
    public static final String PREF_PACKAGES = PrefKeys.APPLOCK_PACKAGES;
    public static final String PREF_TIMEOUT_MINUTES = PrefKeys.APPLOCK_TIMEOUT_MINUTES;

    public static final int MODE_UNTIL_SCREEN_OFF = 0;
    public static final int MODE_ON_LEAVE = 1;
    public static final int MODE_TIMEOUT = 2;
    public static final int[] TIMEOUT_OPTIONS = {1, 5, 15};
    public static final int DEFAULT_TIMEOUT_MINUTES = 5;

    public static final String ACTION_UNLOCKED = "com.s23.enhancements.APP_LOCK_UNLOCKED";
    public static final String EXTRA_TARGET_PACKAGE = "target_package";
    public static final String EXTRA_NONCE = "nonce";
    public static final String EXTRA_USER_ID = "user_id";
    public static final String EXTRA_REMOVE_LOCK = "remove_lock";

    static final String SELF_PACKAGE = "com.s23.enhancements";
    private static final String LAUNCHER_PACKAGE = "com.sec.android.app.launcher";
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
    private long mTimeoutMs = DEFAULT_TIMEOUT_MINUTES * 60_000L;
    private Set<String> mLockedPackages = Collections.emptySet();
    private final Map<String, Long> mUnlockedAtMs = new HashMap<>();
    private String mActivePackage;
    private String mPendingPackage;
    private String mPendingNonce;
    private long mLastPromptMs;

    public static int normalizeTimeoutMinutes(int raw) {
        for (int opt : TIMEOUT_OPTIONS) {
            if (opt == raw) return opt;
        }
        return DEFAULT_TIMEOUT_MINUTES;
    }

    public static Set<String> parsePackages(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<>();
        for (String part : csv.split(",")) {
            String pkg = part.trim();
            if (canLockPackage(pkg)) {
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
                && !LAUNCHER_PACKAGE.equals(trimmed)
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
        updateConfig(enabled, mode, locked, DEFAULT_TIMEOUT_MINUTES);
    }

    public synchronized void updateConfig(
            boolean enabled, int mode, Set<String> locked, int timeoutMinutes) {
        mEnabled = enabled;
        mMode = (mode == MODE_ON_LEAVE || mode == MODE_TIMEOUT) ? mode : MODE_UNTIL_SCREEN_OFF;
        mTimeoutMs = normalizeTimeoutMinutes(timeoutMinutes) * 60_000L;
        mLockedPackages = locked == null ? Collections.emptySet() : new HashSet<>(locked);
        if (!mEnabled) {
            mUnlockedAtMs.clear();
            mActivePackage = null;
            mPendingPackage = null;
            mPendingNonce = null;
        } else {
            mUnlockedAtMs.keySet().removeIf(key -> !mLockedPackages.contains(packageFromKey(key)));
        }
    }

    private static String userPackageKey(int userId, String pkg) {
        return userId + ":" + pkg;
    }

    private static String packageFromKey(String key) {
        if (key == null) return "";
        int sep = key.indexOf(':');
        return sep >= 0 ? key.substring(sep + 1) : key;
    }

    /** Evaluates a foreground package transition for user 0. */
    public synchronized String onForegroundPackage(String pkg, long nowMs) {
        return onForegroundPackage(0, pkg, nowMs);
    }

    /**
     * Evaluates a foreground package transition for {@code userId}, isolating unlock state
     * across personal, Work Profile, and Dual Messenger users.
     *
     * @return a fresh one-time nonce if the lock screen must be shown for {@code pkg}, or null
     */
    public synchronized String onForegroundPackage(int userId, String pkg, long nowMs) {
        if (!mEnabled || pkg == null || pkg.isEmpty() || isTransientPackage(pkg)) {
            return null;
        }
        String scopedKey = userPackageKey(userId, pkg);
        if (!scopedKey.equals(mPendingPackage)) {
            mPendingPackage = null;
            mPendingNonce = null;
        }
        if (mActivePackage != null && !scopedKey.equals(mActivePackage)) {
            if (mMode == MODE_ON_LEAVE) {
                mUnlockedAtMs.remove(mActivePackage);
            } else if (mMode == MODE_TIMEOUT && mUnlockedAtMs.containsKey(mActivePackage)) {
                mUnlockedAtMs.put(mActivePackage, nowMs);
            }
        }
        mActivePackage = scopedKey;
        if (!mLockedPackages.contains(pkg)) {
            return null;
        }
        Long unlockedAt = mUnlockedAtMs.get(scopedKey);
        if (unlockedAt != null) {
            if (mMode == MODE_TIMEOUT && (nowMs < unlockedAt || nowMs - unlockedAt >= mTimeoutMs)) {
                mUnlockedAtMs.remove(scopedKey);
            } else {
                return null;
            }
        }
        if (scopedKey.equals(mPendingPackage) && nowMs - mLastPromptMs < PROMPT_DEBOUNCE_MS) {
            return null;
        }
        String nonce = UUID.randomUUID().toString();
        mPendingPackage = scopedKey;
        mPendingNonce = nonce;
        mLastPromptMs = nowMs;
        return nonce;
    }

    public synchronized boolean onUnlocked(String pkg, String nonce) {
        return onUnlocked(0, pkg, nonce, mLastPromptMs);
    }

    public synchronized boolean onUnlocked(int userId, String pkg, String nonce) {
        return onUnlocked(userId, pkg, nonce, mLastPromptMs);
    }

    public synchronized boolean onUnlocked(int userId, String pkg, String nonce, long nowMs) {
        if (pkg == null || nonce == null) return false;
        String scopedKey = userPackageKey(userId, pkg);
        if (!scopedKey.equals(mPendingPackage) || !nonce.equals(mPendingNonce)) {
            return false;
        }
        mPendingPackage = null;
        mPendingNonce = null;
        mUnlockedAtMs.put(scopedKey, nowMs);
        mActivePackage = scopedKey;
        return true;
    }

    public synchronized void onScreenOff() {
        mUnlockedAtMs.clear();
        mActivePackage = null;
        mPendingPackage = null;
        mPendingNonce = null;
    }
}
