package com.s23.enhancements;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Pure-Java state machine and nonce registries for Pause Point (mindful delay before opening
 * distracting apps, inspired by Android 17 / One UI 9.5 Pause Point).
 */
public final class PausePointPolicy {

    public static final String PREF_ENABLED = PrefKeys.PAUSE_POINT_ENABLED;
    public static final String PREF_PACKAGES = PrefKeys.PAUSE_POINT_PACKAGES;
    public static final String PREF_WEBSITES = PrefKeys.PAUSE_POINT_WEBSITES;
    public static final String PREF_SECONDS = PrefKeys.PAUSE_POINT_SECONDS;
    public static final String PREF_COOLDOWN_MINUTES = PrefKeys.PAUSE_POINT_COOLDOWN_MINUTES;
    public static final String PREF_PHOTO_MODE = PrefKeys.PAUSE_POINT_PHOTO_MODE;
    public static final String PREF_ALBUM_ID = PrefKeys.PAUSE_POINT_ALBUM_ID;
    public static final String PREF_ALBUM_NAME = PrefKeys.PAUSE_POINT_ALBUM_NAME;
    public static final String PREF_PERSON_ID = PrefKeys.PAUSE_POINT_PERSON_ID;
    public static final String PREF_PERSON_NAME = PrefKeys.PAUSE_POINT_PERSON_NAME;
    public static final String PREF_MESSAGE = PrefKeys.PAUSE_POINT_MESSAGE;

    public static final String WEB_TARGET_PREFIX = "web:";
    public static final String[] DEFAULT_WEBSITE_PRESETS = {
            "youtube.com",
            "instagram.com",
            "tiktok.com",
            "reddit.com",
            "x.com",
            "facebook.com",
            "twitch.tv"
    };
    private static final Pattern DOMAIN_PATTERN = Pattern.compile("^[a-z0-9.-]+$");

    public static final int[] SECONDS_OPTIONS = {5, 10, 15, 20};
    public static final int DEFAULT_SECONDS = 10;

    public static final int[] COOLDOWN_OPTIONS = {0, 5, 10, 15, 30};
    public static final int DEFAULT_COOLDOWN_MINUTES = 5;

    public static final int PHOTO_MODE_NONE = 0;
    public static final int PHOTO_MODE_ALBUM = 1;
    public static final int PHOTO_MODE_PICKED = 2;
    public static final int PHOTO_MODE_PERSON_PET = 3;

    public static final String ALBUM_FAVORITES = "__favorites__";

    public static final String ACTION_PROCEED = "com.s23.enhancements.PAUSE_POINT_PROCEED";
    public static final String ACTION_CLOSE = "com.s23.enhancements.PAUSE_POINT_CLOSE";
    public static final String EXTRA_TARGET_PACKAGE = "target_package";
    public static final String EXTRA_ORIGIN_PACKAGE = "origin_package";
    public static final String EXTRA_NONCE = "nonce";
    public static final String EXTRA_USER_ID = "user_id";
    public static final String EXTRA_GRANT_MINUTES = "grant_minutes";
    public static final String EXTRA_PREVIEW = "preview";

    private static final long PROMPT_DEBOUNCE_MS = 1500L;
    public static final long NONCE_TTL_MS = 60_000L;
    private static final int MAX_NONCES = 32;

    private static final Map<String, NonceEntry> PAUSE_NONCES = new ConcurrentHashMap<>();
    private static final Map<String, NonceEntry> PREVIEW_NONCES = new ConcurrentHashMap<>();

    private static final class NonceEntry {
        final int userId;
        final String pkg;
        final String originPackage;
        final long expiresAtMs;

        NonceEntry(int userId, String pkg, String originPackage, long expiresAtMs) {
            this.userId = userId;
            this.pkg = pkg;
            this.originPackage = originPackage;
            this.expiresAtMs = expiresAtMs;
        }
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

    public static int normalizeSeconds(int raw) {
        for (int opt : SECONDS_OPTIONS) {
            if (opt == raw) return opt;
        }
        return DEFAULT_SECONDS;
    }

    public static int normalizeCooldownMinutes(int raw) {
        for (int opt : COOLDOWN_OPTIONS) {
            if (opt == raw) return opt;
        }
        return DEFAULT_COOLDOWN_MINUTES;
    }

    public static int normalizePhotoMode(int raw) {
        return (raw == PHOTO_MODE_ALBUM || raw == PHOTO_MODE_PICKED || raw == PHOTO_MODE_PERSON_PET)
                ? raw : PHOTO_MODE_NONE;
    }

    public static boolean isWebTarget(String target) {
        return target != null && target.startsWith(WEB_TARGET_PREFIX)
                && normalizeDomain(target.substring(WEB_TARGET_PREFIX.length())) != null;
    }

    public static String webTarget(String domain) {
        String norm = normalizeDomain(domain);
        return norm == null ? null : WEB_TARGET_PREFIX + norm;
    }

    public static String displayTarget(String target) {
        if (target == null) return "";
        return target.startsWith(WEB_TARGET_PREFIX)
                ? target.substring(WEB_TARGET_PREFIX.length())
                : target;
    }

    public static boolean canPauseTarget(String target) {
        return AppLockPolicy.canLockPackage(target) || isWebTarget(target);
    }

    /**
     * Normalizes a user-entered domain or URL into a bare lowercase host without scheme, path,
     * query, fragment, port, or leading {@code www.}/{@code m.}. Returns {@code null} if invalid.
     */
    public static String normalizeDomain(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.indexOf('\n') >= 0 || s.indexOf('\t') >= 0) {
            return null;
        }
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            s = s.substring(scheme + 3);
        }
        int endAuth = s.length();
        int slash = s.indexOf('/');
        if (slash >= 0 && slash < endAuth) endAuth = slash;
        int q = s.indexOf('?');
        if (q >= 0 && q < endAuth) endAuth = q;
        int hash = s.indexOf('#');
        if (hash >= 0 && hash < endAuth) endAuth = hash;
        s = s.substring(0, endAuth);
        if (s.indexOf(' ') >= 0) {
            return null;
        }
        int at = s.lastIndexOf('@');
        if (at >= 0) s = s.substring(at + 1);
        int colon = s.indexOf(':');
        if (colon >= 0) s = s.substring(0, colon);
        if (s.startsWith("www.")) s = s.substring(4);
        else if (s.startsWith("m.")) s = s.substring(2);
        if (s.length() < 3 || s.indexOf('.') < 0
                || s.startsWith(".") || s.endsWith(".") || s.contains("..")) {
            return null;
        }
        if (!DOMAIN_PATTERN.matcher(s).matches()) {
            return null;
        }
        String tld = s.substring(s.lastIndexOf('.') + 1);
        if (tld.length() < 2) return null;
        return s;
    }

    /** Extracts a normalized host from a browser URL bar text, ignoring search queries. */
    public static String extractHost(CharSequence text) {
        if (text == null) return null;
        String s = text.toString().trim();
        if (s.isEmpty() || s.indexOf('\n') >= 0) return null;
        return normalizeDomain(s);
    }

    /** Returns the configured domain matching {@code host} (exact or subdomain), else {@code null}. */
    public static String matchDomain(String host, Set<String> configuredDomains) {
        if (host == null || configuredDomains == null || configuredDomains.isEmpty()) return null;
        String h = normalizeDomain(host);
        if (h == null) return null;
        String best = null;
        for (String raw : configuredDomains) {
            String d = normalizeDomain(raw);
            if (d == null) continue;
            if (h.equals(d) || h.endsWith("." + d)) {
                if (best == null || d.length() > best.length()) {
                    best = d;
                }
            }
        }
        return best;
    }

    public static Set<String> parseDomains(String csv) {
        if (csv == null || csv.trim().isEmpty()) return Collections.emptySet();
        Set<String> out = new LinkedHashSet<>();
        for (String part : csv.split(",")) {
            String d = normalizeDomain(part);
            if (d != null) out.add(d);
        }
        return out;
    }

    public static String formatDomains(Set<String> domains) {
        if (domains == null || domains.isEmpty()) return "";
        List<String> sorted = new ArrayList<>();
        for (String raw : domains) {
            String d = normalizeDomain(raw);
            if (d != null && !sorted.contains(d)) sorted.add(d);
        }
        if (sorted.isEmpty()) return "";
        Collections.sort(sorted);
        return String.join(",", sorted);
    }

    /** Register a single-use pause nonce issued by SystemUI or a supported browser. */
    public static boolean registerPauseNonce(int userId, String pkg, String nonce) {
        return registerPauseNonce(userId, pkg, nonce, "com.android.systemui", System.currentTimeMillis());
    }

    public static boolean registerPauseNonce(int userId, String pkg, String nonce, String originPackage) {
        return registerPauseNonce(userId, pkg, nonce, originPackage, System.currentTimeMillis());
    }

    static boolean registerPauseNonce(int userId, String pkg, String nonce, long nowMs) {
        return registerPauseNonce(userId, pkg, nonce, "com.android.systemui", nowMs);
    }

    static boolean registerPauseNonce(int userId, String pkg, String nonce, String originPackage, long nowMs) {
        if (!canPauseTarget(pkg) || nonce == null || nonce.length() < 3 || nonce.length() > 128
                || originPackage == null || originPackage.isEmpty()) {
            return false;
        }
        PAUSE_NONCES.entrySet().removeIf(e -> e.getValue().expiresAtMs < nowMs);
        evictOldestIfFull(PAUSE_NONCES);
        PAUSE_NONCES.putIfAbsent(nonce, new NonceEntry(userId, pkg, originPackage, nowMs + NONCE_TTL_MS));
        return true;
    }

    /** Consume a registered pause nonce and return the authenticated origin package, or null. */
    public static String consumePauseNonceForOrigin(int userId, String pkg, String nonce) {
        return consumePauseNonceForOrigin(userId, pkg, nonce, System.currentTimeMillis());
    }

    static String consumePauseNonceForOrigin(int userId, String pkg, String nonce, long nowMs) {
        if (pkg == null || nonce == null || nonce.isEmpty()) return null;
        NonceEntry entry = PAUSE_NONCES.remove(nonce);
        if (entry == null) return null;
        if (entry.expiresAtMs >= nowMs && entry.userId == userId && pkg.equals(entry.pkg)) {
            return entry.originPackage;
        }
        return null;
    }

    /** Consume a registered pause nonce; true only once for the exact (userId, pkg). */
    public static boolean consumePauseNonce(int userId, String pkg, String nonce) {
        return consumePauseNonceForOrigin(userId, pkg, nonce, System.currentTimeMillis()) != null;
    }

    static boolean consumePauseNonce(int userId, String pkg, String nonce, long nowMs) {
        return consumePauseNonceForOrigin(userId, pkg, nonce, nowMs) != null;
    }

    /** Mint a single-use preview nonce so only the in-app Preview button can open preview mode. */
    public static String mintPreviewNonce() {
        return mintPreviewNonce(System.currentTimeMillis());
    }

    static String mintPreviewNonce(long nowMs) {
        PREVIEW_NONCES.entrySet().removeIf(e -> e.getValue().expiresAtMs < nowMs);
        evictOldestIfFull(PREVIEW_NONCES);
        String nonce = UUID.randomUUID().toString();
        PREVIEW_NONCES.put(nonce, new NonceEntry(0, "", "", nowMs + NONCE_TTL_MS));
        return nonce;
    }

    private static void evictOldestIfFull(Map<String, NonceEntry> map) {
        while (map.size() >= MAX_NONCES) {
            String oldestKey = null;
            long oldestExp = Long.MAX_VALUE;
            for (Map.Entry<String, NonceEntry> e : map.entrySet()) {
                if (e.getValue().expiresAtMs < oldestExp) {
                    oldestExp = e.getValue().expiresAtMs;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey == null) break;
            map.remove(oldestKey);
        }
    }

    /** Consume a single-use preview nonce; true only once before expiry. */
    public static boolean consumePreviewNonce(String nonce) {
        return consumePreviewNonce(nonce, System.currentTimeMillis());
    }

    static boolean consumePreviewNonce(String nonce, long nowMs) {
        if (nonce == null || nonce.isEmpty()) return false;
        NonceEntry entry = PREVIEW_NONCES.remove(nonce);
        return entry != null && entry.expiresAtMs >= nowMs;
    }

    private boolean mEnabled;
    private int mDefaultCooldownMinutes = DEFAULT_COOLDOWN_MINUTES;
    private Set<String> mTargetPackages = Collections.emptySet();
    /**
     * Maps {@code userId:pkg} to the elapsedRealtime deadline until which opening is allowed.
     * Value {@code 0L} means allowed only while the app stays in foreground (re-pauses on leave).
     */
    private final Map<String, Long> mAllowedUntilMs = new HashMap<>();
    private final Set<String> mActivePackages = new LinkedHashSet<>();
    private String mPendingKey;
    private String mPendingNonce;
    private long mLastPromptMs;

    public synchronized void updateConfig(boolean enabled, Set<String> targets, int defaultCooldownMinutes) {
        mEnabled = enabled;
        mDefaultCooldownMinutes = normalizeCooldownMinutes(defaultCooldownMinutes);
        mTargetPackages = targets == null ? Collections.emptySet() : new HashSet<>(targets);
        if (!mEnabled) {
            mAllowedUntilMs.clear();
            mActivePackages.clear();
            mPendingKey = null;
            mPendingNonce = null;
        } else {
            mAllowedUntilMs.keySet().removeIf(k -> !mTargetPackages.contains(packageFromKey(k)));
            mActivePackages.removeIf(k -> !mTargetPackages.contains(packageFromKey(k)));
        }
    }

    public synchronized void onScreenOff() {
        mAllowedUntilMs.entrySet().removeIf(e -> e.getValue() == 0L);
        mActivePackages.clear();
        mPendingKey = null;
        mPendingNonce = null;
    }

    public synchronized void onClose(int userId, String pkg, String nonce) {
        if (pkg == null) return;
        String key = AppLockPolicy.userPackageKey(userId, pkg);
        if (key.equals(mPendingKey) && (nonce == null || nonce.isEmpty() || nonce.equals(mPendingNonce))) {
            mPendingKey = null;
            mPendingNonce = null;
        }
    }

    public synchronized boolean onProceed(int userId, String pkg, String nonce, int grantMinutes, long nowMs) {
        if (pkg == null || nonce == null || nonce.isEmpty()) return false;
        String key = AppLockPolicy.userPackageKey(userId, pkg);
        if (!key.equals(mPendingKey) || !nonce.equals(mPendingNonce)) {
            return false;
        }
        mPendingKey = null;
        mPendingNonce = null;
        int effective = grantMinutes >= 0 ? normalizeCooldownMinutes(grantMinutes) : mDefaultCooldownMinutes;
        if (effective == 0) {
            mAllowedUntilMs.put(key, 0L);
        } else {
            mAllowedUntilMs.put(key, nowMs + effective * 60_000L);
        }
        mActivePackages.add(key);
        return true;
    }

    public synchronized PromptRequest onVisiblePackages(Set<String> visibleScoped, long nowMs) {
        if (!mEnabled || mTargetPackages.isEmpty() || visibleScoped == null || visibleScoped.isEmpty()) {
            return null;
        }
        if (mPendingKey != null && !visibleScoped.contains(mPendingKey)) {
            mPendingKey = null;
            mPendingNonce = null;
        }
        // Any foreground-only (0L) pass expires as soon as the user navigates away from that app.
        for (String prev : new HashSet<>(mActivePackages)) {
            if (!visibleScoped.contains(prev)) {
                mActivePackages.remove(prev);
                Long until = mAllowedUntilMs.get(prev);
                if (until != null && until == 0L) {
                    mAllowedUntilMs.remove(prev);
                }
            }
        }
        // Expire timed passes once their deadline has elapsed.
        mAllowedUntilMs.entrySet().removeIf(e -> e.getValue() > 0L && nowMs >= e.getValue());

        for (String scopedKey : visibleScoped) {
            String pkg = packageFromKey(scopedKey);
            if (!mTargetPackages.contains(pkg)) continue;
            if (mAllowedUntilMs.containsKey(scopedKey)) {
                mActivePackages.add(scopedKey);
                continue;
            }
            if (scopedKey.equals(mPendingKey) && mPendingNonce != null) {
                if ((nowMs - mLastPromptMs) < PROMPT_DEBOUNCE_MS) {
                    return null;
                }
                mLastPromptMs = nowMs;
                return new PromptRequest(userIdFromKey(scopedKey), pkg, mPendingNonce);
            }
            String nonce = UUID.randomUUID().toString();
            mPendingKey = scopedKey;
            mPendingNonce = nonce;
            mLastPromptMs = nowMs;
            return new PromptRequest(userIdFromKey(scopedKey), pkg, nonce);
        }
        return null;
    }

    private static String packageFromKey(String key) {
        if (key == null) return "";
        int sep = key.indexOf(':');
        return sep >= 0 ? key.substring(sep + 1) : key;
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
}
