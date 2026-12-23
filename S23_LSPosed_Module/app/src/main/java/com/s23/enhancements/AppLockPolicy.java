package com.s23.enhancements;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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

    /** Shared lock serializing PREF_PACKAGES read-modify-write across Provider/Activity/UI. */
    public static final Object PREF_PACKAGES_LOCK = new Object();

    // Pending remove-lock nonces, minted by the provider for the launcher hook and
    // consumed by AppLockActivity in this (the module app's) process. Any registered
    // nonce is single-use; entries expire after REMOVE_NONCE_TTL_MS.
    private static final Map<String, NonceEntry> REMOVE_NONCES = new ConcurrentHashMap<>();
    // Pending lock-mode nonces, registered by AppLockHook via LocalSummaryProvider
    // and consumed by AppLockActivity so third-party apps cannot spoof lock prompts.
    private static final Map<String, NonceEntry> LOCK_NONCES = new ConcurrentHashMap<>();
    private static final int MAX_NONCES = 32;

    private static final class NonceEntry {
        final int userId;
        final String pkg;
        final long expiresAtMs;

        NonceEntry(int userId, String pkg, long expiresAtMs) {
            this.userId = userId;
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
        purgeNonces(REMOVE_NONCES, nowMs);
        String nonce = UUID.randomUUID().toString();
        REMOVE_NONCES.put(nonce, new NonceEntry(0, pkg, nowMs + REMOVE_NONCE_TTL_MS));
        return nonce;
    }

    /** Consume a remove-lock nonce; true only the first time, for the right package. */
    public static boolean consumeRemoveNonce(String pkg, String nonce) {
        return consumeRemoveNonce(pkg, nonce, System.currentTimeMillis());
    }

    static boolean consumeRemoveNonce(String pkg, String nonce, long nowMs) {
        if (pkg == null || nonce == null || nonce.isEmpty()) return false;
        NonceEntry entry = REMOVE_NONCES.remove(nonce);
        if (entry == null) return false;
        return entry.expiresAtMs >= nowMs && pkg.equals(entry.pkg);
    }

    /** Register a single-use lock-mode nonce issued by SystemUI's {@link AppLockHook}. */
    public static boolean registerLockNonce(int userId, String pkg, String nonce) {
        return registerLockNonce(userId, pkg, nonce, System.currentTimeMillis());
    }

    static boolean registerLockNonce(int userId, String pkg, String nonce, long nowMs) {
        if (!canLockPackage(pkg) || nonce == null || nonce.isEmpty()) return false;
        purgeNonces(LOCK_NONCES, nowMs);
        if (LOCK_NONCES.size() >= MAX_NONCES) {
            LOCK_NONCES.clear();
        }
        LOCK_NONCES.put(nonce, new NonceEntry(userId, pkg, nowMs + REMOVE_NONCE_TTL_MS));
        return true;
    }

    /** Consume a registered lock-mode nonce; true only once for the exact (userId, pkg). */
    public static boolean consumeLockNonce(int userId, String pkg, String nonce) {
        return consumeLockNonce(userId, pkg, nonce, System.currentTimeMillis());
    }

    static boolean consumeLockNonce(int userId, String pkg, String nonce, long nowMs) {
        if (pkg == null || nonce == null || nonce.isEmpty()) return false;
        NonceEntry entry = LOCK_NONCES.remove(nonce);
        if (entry == null) return false;
        return entry.expiresAtMs >= nowMs && entry.userId == userId && pkg.equals(entry.pkg);
    }

    private static void purgeNonces(Map<String, NonceEntry> map, long nowMs) {
        map.entrySet().removeIf(e -> e.getValue().expiresAtMs < nowMs);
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
    private final Set<String> mActivePackages = new LinkedHashSet<>();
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
        return PatchedAppRestarter.isValidPackageName(trimmed)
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
            mActivePackages.clear();
            mPendingPackage = null;
            mPendingNonce = null;
        } else {
            mUnlockedAtMs.keySet().removeIf(key -> !mLockedPackages.contains(packageFromKey(key)));
            mActivePackages.removeIf(key -> !mLockedPackages.contains(packageFromKey(key)));
        }
    }

    public static String userPackageKey(int userId, String pkg) {
        return userId + ":" + pkg;
    }

    private static int userIdFromKey(String key) {
        if (key == null) return 0;
        int sep = key.indexOf(':');
        if (sep <= 0) return 0;
        try {
            return Integer.parseInt(key.substring(0, sep));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String packageFromKey(String key) {
        if (key == null) return "";
        int sep = key.indexOf(':');
        return sep >= 0 ? key.substring(sep + 1) : key;
    }

    public static final class PromptRequest {
        public final int userId;
        public final String packageName;
        public final String nonce;

        PromptRequest(int userId, String packageName, String nonce) {
            this.userId = userId;
            this.packageName = packageName;
            this.nonce = nonce;
        }
    }

    public synchronized boolean hasPendingPrompt() {
        return mPendingPackage != null;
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
        Set<String> single = new LinkedHashSet<>(1);
        single.add(userPackageKey(userId, pkg));
        PromptRequest req = onVisiblePackages(single, nowMs);
        return req != null && pkg.equals(req.packageName) && userId == req.userId ? req.nonce : null;
    }

    /**
     * Evaluates the full set of currently visible non-transient tasks (supporting split-screen and
     * pop-up multi-window without one visible pane evicting another).
     *
     * @return at most one pending prompt request if any visible locked package needs authentication
     */
    public synchronized PromptRequest onVisiblePackages(Set<String> visibleScopedKeys, long nowMs) {
        if (!mEnabled || visibleScopedKeys == null || visibleScopedKeys.isEmpty()) {
            return null;
        }
        Set<String> visible = new LinkedHashSet<>();
        for (String key : visibleScopedKeys) {
            String pkg = packageFromKey(key);
            if (!pkg.isEmpty() && !isTransientPackage(pkg)) {
                visible.add(key);
            }
        }
        if (visible.isEmpty()) return null;

        if (mPendingPackage != null && !visible.contains(mPendingPackage)) {
            mPendingPackage = null;
            mPendingNonce = null;
        }

        // Handle packages that just left the foreground.
        Set<String> previouslyActive = new HashSet<>(mActivePackages);
        for (String prevKey : previouslyActive) {
            if (!visible.contains(prevKey)) {
                if (mMode == MODE_ON_LEAVE) {
                    mUnlockedAtMs.remove(prevKey);
                } else if (mMode == MODE_TIMEOUT && mUnlockedAtMs.containsKey(prevKey)) {
                    // Timeout measures time after leaving the app.
                    mUnlockedAtMs.put(prevKey, nowMs);
                }
                mActivePackages.remove(prevKey);
            }
        }

        for (String scopedKey : visible) {
            String pkg = packageFromKey(scopedKey);
            boolean wasActive = previouslyActive.contains(scopedKey);
            mActivePackages.add(scopedKey);
            if (!mLockedPackages.contains(pkg)) {
                continue;
            }
            Long unlockedAt = mUnlockedAtMs.get(scopedKey);
            if (unlockedAt != null) {
                // Only expire MODE_TIMEOUT while returning from outside; never lock mid-use.
                if (mMode == MODE_TIMEOUT && !wasActive
                        && (nowMs < unlockedAt || nowMs - unlockedAt >= mTimeoutMs)) {
                    mUnlockedAtMs.remove(scopedKey);
                } else {
                    continue;
                }
            }
            if (scopedKey.equals(mPendingPackage) && mPendingNonce != null) {
                if (nowMs - mLastPromptMs < PROMPT_DEBOUNCE_MS) {
                    return null;
                }
                // Keep the already-active nonce stable so AppLockActivity doesn't drop a newly
                // re-minted nonce while the user is mid-authentication.
                mLastPromptMs = nowMs;
                return new PromptRequest(userIdFromKey(scopedKey), pkg, mPendingNonce);
            }
            String nonce = UUID.randomUUID().toString();
            mPendingPackage = scopedKey;
            mPendingNonce = nonce;
            mLastPromptMs = nowMs;
            return new PromptRequest(userIdFromKey(scopedKey), pkg, nonce);
        }
        return null;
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
        mActivePackages.add(scopedKey);
        return true;
    }

    public synchronized void onScreenOff() {
        mUnlockedAtMs.clear();
        mActivePackages.clear();
        mPendingPackage = null;
        mPendingNonce = null;
    }
}
