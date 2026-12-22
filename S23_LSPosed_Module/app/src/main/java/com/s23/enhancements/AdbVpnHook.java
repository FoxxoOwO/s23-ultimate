package com.s23.enhancements;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.provider.Settings;
import android.util.Log;

/** Allows wireless ADB to stay on when the device has no Wi-Fi but is reachable over VPN.
 *
 * Android normally disables adb_wifi_enabled on WIFI_STATE_CHANGED / NETWORK_STATE_CHANGED and
 * refuses to start the TLS server when getCurrentWifiApInfo() returns null. These hooks are
 * installed in system_server; they take effect on the next boot (no reboot performed by us).
 */
public final class AdbVpnHook {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.ADB_VPN;
    /** SSID/BSSID of the synthetic AdbConnectionInfo used when no Wi-Fi is connected. */
    private static final String VPN_SENTINEL = "VPN";

    private AdbVpnHook() {
    }

    private static boolean enabled(HookEntry entry) {
        Context ctx = entry.appContext();
        if (ctx == null) return false;
        long token = Binder.clearCallingIdentity();
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), SettingsMirror.PREFIX + PREF, 0) != 0;
        } catch (Throwable ignored) {
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        // 1. Ignore Wi-Fi broadcasts that would reset adb_wifi_enabled to 0.
        try {
            Class<?> receiver = findWifiReceiverClass(cl);
            if (receiver == null) {
                throw new ClassNotFoundException("AdbDebuggingHandler BroadcastReceiver not found");
            }
            entry.hookAllMethods(receiver, "onReceive", chain -> {
                if (!enabled(entry)) return chain.proceed();
                Object arg = chain.getArg(1);
                if (!(arg instanceof Intent)) return chain.proceed();
                String action = ((Intent) arg).getAction();
                if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(action)
                        || WifiManager.NETWORK_STATE_CHANGED_ACTION.equals(action)
                        || ConnectivityManager.CONNECTIVITY_ACTION.equals(action)) {
                    Log.i(TAG, "Suppressed Wi-Fi ADB disable broadcast: " + action);
                    return null;
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked AdbDebuggingManager broadcast receiver for VPN ADB");
        } catch (Throwable t) {
            Log.w(TAG, "VPN ADB receiver hook failed: " + t);
        }

        // 2. Provide a synthetic connection info so MSG_ADBDWIFI_ENABLE does not bail out, and
        //    treat that network as trusted (BSSID allowlist would otherwise reject it).
        try {
            Class<?> manager = cl.loadClass("com.android.server.adb.AdbDebuggingManager");
            Class<?> infoCls = cl.loadClass(
                    "com.android.server.adb.AdbDebuggingManager$AdbConnectionInfo");
            entry.hookAllMethods(manager, "getCurrentWifiApInfo", chain -> {
                if (!enabled(entry)) return chain.proceed();
                Object real = chain.proceed();
                if (real != null) return real;
                try {
                    return infoCls.getConstructor(String.class, String.class)
                            .newInstance(VPN_SENTINEL, VPN_SENTINEL);
                } catch (Throwable t) {
                    Log.w(TAG, "VPN AdbConnectionInfo failed: " + t);
                    return null;
                }
            });
            entry.hookAllMethods(manager, "verifyWifiNetwork", chain -> {
                if (!enabled(entry)) return chain.proceed();
                // Trust only the synthetic entry above; real APs still have to pass the stock
                // BSSID allowlist, otherwise the toggle would disable that check outright.
                for (Object arg : chain.getArgs()) {
                    if (VPN_SENTINEL.equals(arg)) return Boolean.TRUE;
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked AdbDebuggingManager Wi-Fi checks for VPN ADB");
        } catch (Throwable t) {
            Log.w(TAG, "VPN ADB manager hook failed: " + t);
        }
    }

    private static Class<?> findWifiReceiverClass(ClassLoader cl) {
        String base = "com.android.server.adb.AdbDebuggingManager$AdbDebuggingHandler$";
        for (int i = 1; i <= 6; i++) {
            try {
                Class<?> candidate = cl.loadClass(base + i);
                if (BroadcastReceiver.class.isAssignableFrom(candidate)) {
                    return candidate;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
