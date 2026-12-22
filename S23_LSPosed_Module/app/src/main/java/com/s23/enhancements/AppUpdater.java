package com.s23.enhancements;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import com.s23.enhancements.ui.oneui.OneUiDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.HttpsURLConnection;

/**
 * Checks GitHub Releases (FoxxoOwO/s23-ultimate) for newer APK builds and installs
 * them via PackageInstaller.
 */
public final class AppUpdater {

    private static final String TAG = "S23Enhancer";
    private static final String LATEST_RELEASE_URL =
            "https://api.github.com/repos/FoxxoOwO/s23-ultimate/releases/latest";
    private static final String KEY_AUTO_UPDATE = PrefKeys.APP_AUTO_UPDATE;
    private static final String KEY_LAST_CHECK_MS = PrefKeys.APP_LAST_UPDATE_CHECK_MS;
    private static final long CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;
    private static final int TIMEOUT_MS = 10_000;
    private static final long MAX_APK_BYTES = 150L * 1024L * 1024L;
    /** Upper bound for the release JSON; a normal latest-release payload is a few KB. */
    static final int MAX_JSON_BYTES = 2 * 1024 * 1024;
    private static final AtomicBoolean sChecking = new AtomicBoolean(false);
    private static final AtomicBoolean sUserInitiated = new AtomicBoolean(false);
    private static final AtomicBoolean sDownloading = new AtomicBoolean(false);

    private static final class ReleaseInfo {
        final String tag;
        final String body;
        final String htmlUrl;
        final String apkUrl;
        final String apkSha256;

        ReleaseInfo(String tag, String body, String htmlUrl, String apkUrl, String apkSha256) {
            this.tag = tag;
            this.body = body;
            this.htmlUrl = htmlUrl;
            this.apkUrl = apkUrl;
            this.apkSha256 = apkSha256;
        }
    }

    private AppUpdater() {
    }

    public static String getCurrentVersion(Context context) {
        if (context == null) return "0";
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "0";
        } catch (Throwable ignored) {
            return "0";
        }
    }

    public static void checkOnStartup(Activity activity, SharedPreferences prefs) {
        if (activity == null || prefs == null) return;
        if (!prefs.getBoolean(KEY_AUTO_UPDATE, true)) return;
        long now = System.currentTimeMillis();
        long last = prefs.getLong(KEY_LAST_CHECK_MS, 0L);
        if (now - last < CHECK_INTERVAL_MS) return;
        runCheck(activity, prefs, false);
    }

    public static void checkNow(Activity activity, SharedPreferences prefs) {
        if (activity == null) return;
        Toast.makeText(activity, R.string.update_checking, Toast.LENGTH_SHORT).show();
        runCheck(activity, prefs, true);
    }

    private static void runCheck(Activity activity, SharedPreferences prefs, boolean userInitiated) {
        if (userInitiated) {
            sUserInitiated.set(true);
        }
        if (!sChecking.compareAndSet(false, true)) {
            return;
        }
        if (!userInitiated) {
            sUserInitiated.set(false);
        }
        final java.lang.ref.WeakReference<Activity> activityRef =
                new java.lang.ref.WeakReference<>(activity);
        final Context appCtx = activity.getApplicationContext();
        final String currentVer = getCurrentVersion(appCtx);
        new Thread(() -> {
            try {
                ReleaseInfo info = fetchLatest(currentVer);
                if (prefs != null) {
                    prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply();
                }
                boolean notifyUser = sUserInitiated.get();
                Activity act = activityRef.get();
                if (act == null || act.isFinishing() || act.isDestroyed()) return;
                if (isNewerVersion(info.tag, currentVer)) {
                    act.runOnUiThread(() -> {
                        Activity ui = activityRef.get();
                        if (ui != null && !ui.isFinishing() && !ui.isDestroyed()) {
                            promptUpdate(ui, info);
                        }
                    });
                } else if (notifyUser) {
                    act.runOnUiThread(() -> {
                        Activity ui = activityRef.get();
                        if (ui != null && !ui.isFinishing() && !ui.isDestroyed()) {
                            Toast.makeText(appCtx,
                                    appCtx.getString(R.string.update_up_to_date, currentVer),
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            } catch (Throwable t) {
                Log.w(TAG, "Update check failed: " + t.getMessage());
                Activity act = activityRef.get();
                if (sUserInitiated.get() && act != null && !act.isFinishing() && !act.isDestroyed()) {
                    String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                    act.runOnUiThread(() -> Toast.makeText(appCtx,
                            appCtx.getString(R.string.update_failed, msg),
                            Toast.LENGTH_LONG).show());
                }
            } finally {
                sUserInitiated.set(false);
                sChecking.set(false);
            }
        }, "s23enh-update-check").start();
    }

    private static ReleaseInfo fetchLatest(String currentVer) throws Exception {
        HttpsURLConnection conn = (HttpsURLConnection) new URL(LATEST_RELEASE_URL).openConnection();
        String raw;
        try {
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "S23Enhancer/" + currentVer);
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                raw = decodeBounded(readBounded(in, MAX_JSON_BYTES), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }

        JSONObject json = new JSONObject(raw);
        String tag = json.optString("tag_name", "").trim();
        String body = json.optString("body", "").trim();
        String htmlUrl = json.optString("html_url", "https://github.com/FoxxoOwO/s23-ultimate/releases").trim();
        String apkUrl = null;
        String apkSha256 = null;
        JSONArray assets = json.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null) continue;
                String name = asset.optString("name", "");
                if (name.endsWith(".apk")) {
                    apkUrl = asset.optString("browser_download_url", "");
                    // GitHub publishes asset digests as "sha256:<hex>"; treat anything else as absent.
                    String digest = asset.optString("digest", "").trim();
                    if (digest.toLowerCase(Locale.ROOT).startsWith("sha256:")) {
                        apkSha256 = digest.substring(7).trim();
                    }
                    break;
                }
            }
        }
        if (tag.isEmpty()) {
            throw new IllegalStateException("Missing release tag");
        }
        return new ReleaseInfo(tag, body, htmlUrl, apkUrl, apkSha256);
    }

    /** Read at most {@code maxBytes}; throws instead of buffering an unbounded response. */
    static byte[] readBounded(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > maxBytes) {
                throw new IllegalStateException("response too large");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String decodeBounded(byte[] data, java.nio.charset.Charset charset) {
        return new String(data, charset);
    }

    static boolean isNewerVersion(String remoteTag, String localVersion) {
        int[] r = parseParts(remoteTag);
        int[] l = parseParts(localVersion);
        int len = Math.max(r.length, l.length);
        for (int i = 0; i < len; i++) {
            int rv = i < r.length ? r[i] : 0;
            int lv = i < l.length ? l[i] : 0;
            if (rv != lv) return rv > lv;
        }
        return false;
    }

    private static int[] parseParts(String version) {
        if (version == null) return new int[]{0};
        String s = version.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        String[] tokens = s.split("\\.");
        int[] out = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            try {
                out[i] = Integer.parseInt(tokens[i].replaceAll("[^0-9]", ""));
            } catch (Throwable ignored) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static void promptUpdate(Activity activity, ReleaseInfo info) {
        String title = activity.getString(R.string.update_available_title, info.tag);
        String message = info.body.isEmpty() ? info.htmlUrl : info.body;
        OneUiDialog.showConfirm(
                activity,
                title,
                message,
                activity.getString(R.string.update_action_install),
                () -> startInstall(activity, info));
    }

    private static void startInstall(Activity activity, ReleaseInfo info) {
        if (info.apkUrl == null || info.apkUrl.isEmpty()) {
            if (info.htmlUrl != null && info.htmlUrl.startsWith("https://github.com/")) {
                Toast.makeText(activity, R.string.update_no_apk, Toast.LENGTH_SHORT).show();
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(info.htmlUrl)));
            }
            return;
        }
        if (!isAllowedDownloadUrl(info.apkUrl)) {
            Toast.makeText(activity,
                    activity.getString(R.string.update_failed,
                            activity.getString(R.string.update_err_disallowed_url)),
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity, R.string.update_perm_required, Toast.LENGTH_LONG).show();
            Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(perm);
            return;
        }
        if (!sDownloading.compareAndSet(false, true)) {
            return;
        }

        Toast.makeText(activity, R.string.update_downloading, Toast.LENGTH_SHORT).show();
        final Context appCtx = activity.getApplicationContext();
        final java.lang.ref.WeakReference<Activity> activityRef =
                new java.lang.ref.WeakReference<>(activity);
        final android.os.Handler mainHandler =
                new android.os.Handler(android.os.Looper.getMainLooper());
        final String currentVer = getCurrentVersion(appCtx);

        new Thread(() -> {
            PackageInstaller pi = null;
            int sessionId = -1;
            PackageInstaller.Session session = null;
            HttpURLConnection conn = null;
            final File apkFile = new File(appCtx.getCacheDir(), "s23enh-update.apk");
            try {
                conn = openWithRedirects(info.apkUrl, currentVer, 5);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("HTTP " + code);
                }

                // Download into our own cache first: a PackageInstaller session cannot be read
                // back, so the APK has to be verified before it is handed to the installer.
                try (InputStream in = conn.getInputStream();
                     OutputStream out = new FileOutputStream(apkFile, false)) {
                    byte[] buf = new byte[16384];
                    long total = 0L;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_APK_BYTES) {
                            throw new SecurityException(appCtx.getString(R.string.update_err_too_large));
                        }
                        out.write(buf, 0, n);
                    }
                }
                conn.disconnect();
                conn = null;

                // Fail closed: an asset without a published digest cannot be integrity-checked.
                if (info.apkSha256 == null) {
                    throw new SecurityException(appCtx.getString(R.string.update_err_no_sha256));
                }
                if (!digestsEqual(info.apkSha256, sha256Hex(apkFile))) {
                    throw new SecurityException(appCtx.getString(R.string.update_err_sha_mismatch));
                }
                // The signer check is a second layer; also verify the APK is actually this app and
                // carries a higher version before handing it to PackageInstaller.
                PackageInfo candidate = appCtx.getPackageManager().getPackageArchiveInfo(
                        apkFile.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
                if (candidate == null) {
                    throw new SecurityException(appCtx.getString(R.string.update_err_unreadable));
                }
                if (!appCtx.getPackageName().equals(candidate.packageName)) {
                    throw new SecurityException(appCtx.getString(R.string.update_err_wrong_package));
                }
                try {
                    PackageInfo installed = appCtx.getPackageManager().getPackageInfo(
                            appCtx.getPackageName(), 0);
                    if (candidate.getLongVersionCode() <= installed.getLongVersionCode()) {
                        throw new SecurityException(appCtx.getString(R.string.update_err_not_newer));
                    }
                } catch (SecurityException se) {
                    throw se;
                } catch (Throwable ignored) {
                }
                // Require the same signing certificate(s) as the installed app.
                String expectedSig = installedSignatureSha256(appCtx);
                String actualSig = apkSignatureSha256(appCtx, apkFile.getAbsolutePath());
                if (!digestsEqual(expectedSig, actualSig)) {
                    throw new SecurityException(appCtx.getString(R.string.update_err_sig_mismatch));
                }

                pi = appCtx.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                // setAppPackageName() was added in API 31; this app still supports API 30.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    params.setAppPackageName(appCtx.getPackageName());
                }
                sessionId = pi.createSession(params);
                session = pi.openSession(sessionId);

                try (InputStream in = new FileInputStream(apkFile);
                     OutputStream out = session.openWrite("update.apk", 0, apkFile.length())) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                    session.fsync(out);
                }

                Activity act = activityRef.get();
                if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                    mainHandler.post(() -> Toast.makeText(
                            appCtx, R.string.update_installing, Toast.LENGTH_SHORT).show());
                }

                Intent callback = new Intent(appCtx, UpdateInstallReceiver.class);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent piIntent = PendingIntent.getBroadcast(appCtx, sessionId, callback, flags);
                session.commit(piIntent.getIntentSender());
            } catch (Throwable t) {
                Log.w(TAG, "Update download/install failed: " + t.getMessage());
                if (session != null) {
                    try {
                        session.abandon();
                    } catch (Throwable ignored) {
                    }
                } else if (pi != null && sessionId >= 0) {
                    try {
                        pi.abandonSession(sessionId);
                    } catch (Throwable ignored) {
                    }
                }
                Activity act = activityRef.get();
                if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                    String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                    mainHandler.post(() -> Toast.makeText(appCtx,
                            appCtx.getString(R.string.update_failed, msg),
                            Toast.LENGTH_LONG).show());
                }
            } finally {
                if (session != null) {
                    try {
                        session.close();
                    } catch (Throwable ignored) {
                    }
                }
                if (conn != null) conn.disconnect();
                if (apkFile.exists() && !apkFile.delete()) {
                    Log.w(TAG, "Could not delete temporary update APK");
                }
                sDownloading.set(false);
            }
        }, "s23enh-update-dl").start();
    }

    /** Constant-time-ish comparison of hex digests; null and empty never match. */
    static boolean digestsEqual(String expected, String actual) {
        if (expected == null || actual == null) return false;
        String e = expected.trim().toLowerCase(Locale.ROOT);
        String a = actual.trim().toLowerCase(Locale.ROOT);
        if (e.isEmpty() || a.isEmpty()) return false;
        return MessageDigest.isEqual(
                e.getBytes(StandardCharsets.UTF_8), a.getBytes(StandardCharsets.UTF_8));
    }

    static String sha256Hex(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        return hex(md.digest());
    }

    static String installedSignatureSha256(Context ctx) {
        try {
            return signatureSha256(ctx.getPackageManager().getPackageInfo(
                    ctx.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES));
        } catch (Throwable t) {
            Log.w(TAG, "Cannot read installed app signature: " + t.getMessage());
            return null;
        }
    }

    static String apkSignatureSha256(Context ctx, String path) {
        try {
            return signatureSha256(ctx.getPackageManager().getPackageArchiveInfo(
                    path, PackageManager.GET_SIGNING_CERTIFICATES));
        } catch (Throwable t) {
            Log.w(TAG, "Cannot read candidate APK signature: " + t.getMessage());
            return null;
        }
    }

    private static String signatureSha256(PackageInfo info) {
        try {
            if (info == null || info.signingInfo == null) return null;
            Signature[] sigs = info.signingInfo.getApkContentsSigners();
            if (sigs == null || sigs.length == 0) return null;
            // Compare the whole signer set, sorted, so lineage/rotated keys are handled the same
            // way the platform handles them at install time.
            TreeSet<String> hashes = new TreeSet<>();
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (Signature sig : sigs) {
                md.reset();
                md.update(sig.toByteArray());
                hashes.add(hex(md.digest()));
            }
            return String.join(",", hashes);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16));
            sb.append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }

    static boolean isAllowedDownloadUrl(String urlStr) {
        if (urlStr == null || urlStr.trim().isEmpty()) return false;
        try {
            URL u = new URL(urlStr.trim());
            if (!"https".equalsIgnoreCase(u.getProtocol())) return false;
            String host = u.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return "github.com".equals(host)
                    || "api.github.com".equals(host)
                    || "objects.githubusercontent.com".equals(host)
                    || "release-assets.githubusercontent.com".equals(host)
                    || host.endsWith(".githubusercontent.com");
        } catch (Throwable t) {
            return false;
        }
    }

    private static HttpURLConnection openWithRedirects(String urlStr, String currentVer, int maxRedirects)
            throws Exception {
        String cur = urlStr;
        for (int i = 0; i <= maxRedirects; i++) {
            if (!isAllowedDownloadUrl(cur)) {
                throw new SecurityException("Disallowed update URL");
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(cur).openConnection();
            try {
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(TIMEOUT_MS);
                conn.setReadTimeout(30_000);
                conn.setRequestProperty("User-Agent", "S23Enhancer/" + currentVer);
                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (loc == null || loc.isEmpty()) {
                        throw new IllegalStateException("Redirect without Location header");
                    }
                    cur = new URL(new URL(cur), loc).toString();
                    continue;
                }
                return conn;
            } catch (Throwable t) {
                conn.disconnect();
                throw t;
            }
        }
        throw new IllegalStateException("Too many redirects");
    }
}
