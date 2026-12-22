package com.s23.enhancements;

import android.annotation.SuppressLint;

import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure helpers and system queries for resolving the device's active ADB TCP endpoint
 * ({@code <ip>:<port>}).
 */
public final class AdbEndpointHelper {

    public static final class InterfaceIpv4 {
        public final String interfaceName;
        public final String hostAddress;

        public InterfaceIpv4(String interfaceName, String hostAddress) {
            this.interfaceName = interfaceName;
            this.hostAddress = hostAddress;
        }
    }

    private AdbEndpointHelper() {
    }

    /** Parses a TCP port string in {@code 1..65535}, or returns {@code -1} if unset/invalid. */
    public static int parseTcpPort(String raw) {
        if (raw == null) return -1;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return -1;
        try {
            int port = Integer.parseInt(trimmed);
            return (port >= 1 && port <= 65535) ? port : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    /** Returns {@code true} if {@code ip} looks like a non-loopback, non-link-local IPv4 address. */
    public static boolean isUsableIpv4(String ip) {
        if (ip == null) return false;
        String trimmed = ip.trim();
        if (!trimmed.contains(".") || trimmed.contains(":")) return false;
        return !trimmed.startsWith("127.")
                && !trimmed.startsWith("169.254.")
                && !trimmed.startsWith("0.");
    }

    /** Ranks network interfaces so VPN and Wi-Fi endpoints are preferred over other links. */
    public static int interfacePriority(String ifaceName) {
        if (ifaceName == null) return 3;
        String lower = ifaceName.toLowerCase(Locale.US);
        if (lower.startsWith("tun")
                || lower.startsWith("wg")
                || lower.startsWith("tailscale")
                || lower.startsWith("ppp")
                || lower.startsWith("utun")) {
            return 0;
        }
        if (lower.startsWith("wlan")
                || lower.startsWith("swlan")
                || lower.startsWith("ap")) {
            return 1;
        }
        if (lower.startsWith("eth") || lower.startsWith("en")) {
            return 2;
        }
        return 3;
    }

    /** Picks the highest-priority usable IPv4 address from {@code candidates}, or {@code null}. */
    public static String selectBestIpv4(List<InterfaceIpv4> candidates) {
        if (candidates == null || candidates.isEmpty()) return null;
        String bestIp = null;
        int bestPriority = Integer.MAX_VALUE;
        for (InterfaceIpv4 entry : candidates) {
            if (entry == null || !isUsableIpv4(entry.hostAddress)) continue;
            int priority = interfacePriority(entry.interfaceName);
            if (priority < bestPriority) {
                bestPriority = priority;
                bestIp = entry.hostAddress.trim();
                if (bestPriority == 0) break;
            }
        }
        return bestIp;
    }

    /** Formats {@code ip:port} when both are valid, or returns {@code null}. */
    public static String formatEndpoint(String ip, int port) {
        if (!isUsableIpv4(ip) || port < 1 || port > 65535) return null;
        return ip.trim() + ":" + port;
    }

    /** Returns the best active non-loopback IPv4 address on this device, or {@code null}. */
    public static String detectLocalIpv4() {
        List<InterfaceIpv4> candidates = new ArrayList<>();
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (nif == null || !nif.isUp() || nif.isLoopback()) continue;
                String name = nif.getName();
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()
                            && !addr.isLinkLocalAddress()) {
                        candidates.add(new InterfaceIpv4(name, addr.getHostAddress()));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return selectBestIpv4(candidates);
    }

    /** Reads the active ADB TCP port from {@code service.adb.tcp.port} / {@code persist.adb.tcp.port}. */
    public static int detectAdbTcpPort() {
        int port = parseTcpPort(getSystemProperty("service.adb.tcp.port"));
        if (port > 0) return port;
        return parseTcpPort(getSystemProperty("persist.adb.tcp.port"));
    }

    @SuppressLint("PrivateApi")
    private static String getSystemProperty(String key) {
        if (key == null || key.isEmpty()) return "";
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            Object val = get.invoke(null, key, "");
            if (val instanceof String && !((String) val).trim().isEmpty()) {
                return ((String) val).trim();
            }
        } catch (Throwable ignored) {
        }
        try {
            ShellExec.Result res = ShellExec.runCapture(new String[]{"getprop", key}, null, 2000L);
            if (res != null && res.exitCode == 0 && res.output != null && !res.output.trim().isEmpty()) {
                return res.output.trim();
            }
        } catch (Throwable ignored) {
        }
        try {
            ShellExec.Result res = ShellExec.runCapture(
                    new String[]{"su", "-c", "getprop " + key}, null, 2000L);
            if (res != null && res.exitCode == 0 && res.output != null) {
                return res.output.trim();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }
}
