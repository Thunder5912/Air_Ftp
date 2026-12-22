package com.thunder5912.airftp.service;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/**
 * Resolves active LAN, Wi-Fi, Ethernet, and Mobile Hotspot (SoftAP) IPv4 addresses
 * across Android 8-16+ and OEM interface naming schemes (ap0, swlan0, softap0, wlan1/2).
 */
public final class NetworkUtils {

    public static final String NO_IP = "0.0.0.0";
    private static final int WIFI_AP_STATE_ENABLED = 13;

    private NetworkUtils() {
    }

    public enum NetworkMode {
        WIFI("Wi-Fi"),
        HOTSPOT("Hotspot"),
        ETHERNET("Ethernet"),
        NONE("No LAN");

        private final String label;

        NetworkMode(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public static final class LanInterfaceInfo {
        public final String ipv4;
        public final String interfaceName;
        public final NetworkMode mode;
        @Nullable
        public final NetworkInterface networkInterface;

        public LanInterfaceInfo(
                @NonNull String ipv4,
                @NonNull String interfaceName,
                @NonNull NetworkMode mode,
                @Nullable NetworkInterface networkInterface
        ) {
            this.ipv4 = ipv4;
            this.interfaceName = interfaceName;
            this.mode = mode;
            this.networkInterface = networkInterface;
        }
    }

    public static final class NetworkSnapshot {
        public final String ipv4;
        public final boolean isLanConnected;
        public final NetworkMode mode;
        public final String interfaceName;
        public final List<LanInterfaceInfo> allLanInterfaces;

        public NetworkSnapshot(
                @NonNull String ipv4,
                boolean isLanConnected,
                @NonNull NetworkMode mode,
                @NonNull String interfaceName,
                @NonNull List<LanInterfaceInfo> allLanInterfaces
        ) {
            this.ipv4 = ipv4;
            this.isLanConnected = isLanConnected;
            this.mode = mode;
            this.interfaceName = interfaceName;
            this.allLanInterfaces = Collections.unmodifiableList(allLanInterfaces);
        }
    }

    @NonNull
    public static NetworkSnapshot getActiveNetworkSnapshot(@NonNull Context context) {
        String wifiClientIp = null;
        String wifiClientIf = null;
        String ethernetIp = null;
        String ethernetIf = null;

        ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null) {
            Network active = cm.getActiveNetwork();
            if (active != null) {
                LanInterfaceInfo info = inspectConnectivityNetwork(cm, active);
                if (info != null) {
                    if (info.mode == NetworkMode.WIFI) {
                        wifiClientIp = info.ipv4;
                        wifiClientIf = info.interfaceName;
                    } else if (info.mode == NetworkMode.ETHERNET) {
                        ethernetIp = info.ipv4;
                        ethernetIf = info.interfaceName;
                    }
                }
            }
            if (wifiClientIp == null || ethernetIp == null) {
                for (Network net : cm.getAllNetworks()) {
                    LanInterfaceInfo info = inspectConnectivityNetwork(cm, net);
                    if (info != null) {
                        if (info.mode == NetworkMode.WIFI && wifiClientIp == null) {
                            wifiClientIp = info.ipv4;
                            wifiClientIf = info.interfaceName;
                        } else if (info.mode == NetworkMode.ETHERNET && ethernetIp == null) {
                            ethernetIp = info.ipv4;
                            ethernetIf = info.interfaceName;
                        }
                    }
                }
            }
        }

        boolean apFlagEnabled = isWifiApEnabledReflect(context);
        List<LanInterfaceInfo> lanInterfaces = discoverAllLanInterfaces(wifiClientIp, wifiClientIf, ethernetIf, apFlagEnabled);

        if (lanInterfaces.isEmpty()) {
            return new NetworkSnapshot(NO_IP, false, NetworkMode.NONE, "", Collections.emptyList());
        }

        // Prefer active Hotspot interface when a hotspot is running (since the TV connects directly to it),
        // otherwise prefer client Wi-Fi, then Ethernet.
        LanInterfaceInfo primary = null;
        for (LanInterfaceInfo info : lanInterfaces) {
            if (info.mode == NetworkMode.HOTSPOT) {
                primary = info;
                break;
            }
        }
        if (primary == null) {
            for (LanInterfaceInfo info : lanInterfaces) {
                if (info.mode == NetworkMode.WIFI) {
                    primary = info;
                    break;
                }
            }
        }
        if (primary == null) {
            primary = lanInterfaces.get(0);
        }

        return new NetworkSnapshot(
                primary.ipv4,
                true,
                primary.mode,
                primary.interfaceName,
                lanInterfaces
        );
    }

    @Nullable
    private static LanInterfaceInfo inspectConnectivityNetwork(
            @NonNull ConnectivityManager cm,
            @NonNull Network network
    ) {
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        if (caps == null) return null;
        NetworkMode mode;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            mode = NetworkMode.WIFI;
        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            mode = NetworkMode.ETHERNET;
        } else {
            return null;
        }

        LinkProperties lp = cm.getLinkProperties(network);
        if (lp == null) return null;
        String ifName = lp.getInterfaceName() != null ? lp.getInterfaceName() : "";

        for (LinkAddress linkAddress : lp.getLinkAddresses()) {
            InetAddress addr = linkAddress.getAddress();
            if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.isSiteLocalAddress()) {
                return new LanInterfaceInfo(addr.getHostAddress(), ifName, mode, findNetworkInterfaceByName(ifName));
            }
        }
        for (LinkAddress linkAddress : lp.getLinkAddresses()) {
            InetAddress addr = linkAddress.getAddress();
            if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                return new LanInterfaceInfo(addr.getHostAddress(), ifName, mode, findNetworkInterfaceByName(ifName));
            }
        }
        return null;
    }

    @NonNull
    private static List<LanInterfaceInfo> discoverAllLanInterfaces(
            @Nullable String wifiClientIp,
            @Nullable String wifiClientIf,
            @Nullable String ethernetIf,
            boolean apFlagEnabled
    ) {
        List<LanInterfaceInfo> results = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) return results;
            for (NetworkInterface nif : Collections.list(interfaces)) {
                if (!nif.isUp() || nif.isLoopback() || nif.isVirtual()) continue;
                String name = nif.getName();
                if (name == null) continue;
                String lower = name.toLowerCase(Locale.US);

                if (isIgnoredInterface(lower)) continue;

                Inet4Address ipv4Addr = findBestIpv4(nif);
                if (ipv4Addr == null) continue;
                String host = ipv4Addr.getHostAddress();
                if (host == null) continue;

                NetworkMode mode = classifyInterface(
                        lower,
                        host,
                        wifiClientIp,
                        wifiClientIf,
                        ethernetIf,
                        apFlagEnabled
                );
                if (mode != null) {
                    results.add(new LanInterfaceInfo(host, name, mode, nif));
                }
            }
        } catch (Exception ignored) {
            // Return whatever was found
        }
        return results;
    }

    static boolean isIgnoredInterface(@NonNull String lowerName) {
        return lowerName.startsWith("lo")
                || lowerName.startsWith("rmnet")
                || lowerName.startsWith("ccmni")
                || lowerName.startsWith("v4-rmnet")
                || lowerName.startsWith("dummy")
                || lowerName.startsWith("tun")
                || lowerName.startsWith("ppp")
                || lowerName.startsWith("ipsec")
                || lowerName.startsWith("sit")
                || lowerName.startsWith("ip6")
                || lowerName.startsWith("clat")
                || lowerName.startsWith("epdg")
                || lowerName.startsWith("r_rmnet")
                || lowerName.startsWith("pdp");
    }

    /**
     * Identifies whether a given Linux network interface is a Mobile Hotspot (SoftAP),
     * client Wi-Fi, or Ethernet LAN link. Package-private for unit testing.
     */
    @Nullable
    static NetworkMode classifyInterface(
            @NonNull String lowerName,
            @NonNull String ipv4,
            @Nullable String wifiClientIp,
            @Nullable String wifiClientIf,
            @Nullable String ethernetIf,
            boolean apFlagEnabled
    ) {
        // Explicit OEM SoftAP / Hotspot interface names
        if (isHotspotInterfaceName(lowerName)) {
            return NetworkMode.HOTSPOT;
        }

        // Exact match with ConnectivityManager's active client Wi-Fi interface
        if (wifiClientIf != null && !wifiClientIf.isEmpty() && lowerName.equalsIgnoreCase(wifiClientIf)) {
            return NetworkMode.WIFI;
        }
        if (wifiClientIp != null && ipv4.equals(wifiClientIp)) {
            return NetworkMode.WIFI;
        }

        // Ethernet interface
        if ((ethernetIf != null && !ethernetIf.isEmpty() && lowerName.equalsIgnoreCase(ethernetIf))
                || lowerName.startsWith("eth")
                || lowerName.startsWith("enp")) {
            return NetworkMode.ETHERNET;
        }

        // Any secondary wlan* interface (or wlan0 when SoftAP is active and client Wi-Fi is not)
        if (lowerName.startsWith("wlan")) {
            if (apFlagEnabled && wifiClientIp == null) {
                return NetworkMode.HOTSPOT;
            }
            // If wlan0 is already client Wi-Fi (or there's a wlan1/wlan2 with a different IP), treat secondary wlan as hotspot
            if (wifiClientIp != null && !ipv4.equals(wifiClientIp)) {
                return NetworkMode.HOTSPOT;
            }
            // Classic Android hotspot gateway IP heuristic when WifiManager reflection is restricted
            if (looksLikeHotspotGatewayIp(ipv4) && wifiClientIp == null) {
                return NetworkMode.HOTSPOT;
            }
            return NetworkMode.WIFI;
        }

        // USB/Wi-Fi tethering bridge or site-local fallback
        if (lowerName.startsWith("rndis") || lowerName.startsWith("bridge") || lowerName.startsWith("br")) {
            return NetworkMode.HOTSPOT;
        }

        return null;
    }

    static boolean isHotspotInterfaceName(@NonNull String lowerName) {
        return lowerName.startsWith("ap")
                || lowerName.startsWith("swlan")
                || lowerName.startsWith("softap")
                || lowerName.startsWith("tether")
                || lowerName.startsWith("wifiap")
                || lowerName.startsWith("uap")
                || lowerName.startsWith("wlan_ap")
                || lowerName.startsWith("p2p-wlan")
                || lowerName.equals("wlan1")
                || lowerName.equals("wlan2");
    }

    static boolean looksLikeHotspotGatewayIp(@NonNull String ipv4) {
        return ipv4.startsWith("192.168.43.")
                || ipv4.startsWith("192.168.137.")
                || ipv4.equals("172.20.10.1")
                || (ipv4.startsWith("192.168.") && ipv4.endsWith(".1"));
    }

    private static boolean isWifiApEnabledReflect(@NonNull Context context) {
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return false;
            try {
                Method isEnabled = wm.getClass().getMethod("isWifiApEnabled");
                Object res = isEnabled.invoke(wm);
                if (res instanceof Boolean) {
                    return (Boolean) res;
                }
            } catch (NoSuchMethodException ignored) {
                // Fall through to getWifiApState
            }
            Method getState = wm.getClass().getMethod("getWifiApState");
            Object state = getState.invoke(wm);
            if (state instanceof Integer) {
                return ((Integer) state) == WIFI_AP_STATE_ENABLED;
            }
        } catch (Throwable ignored) {
            // OEM or Android version restricted reflection
        }
        return false;
    }

    @Nullable
    private static Inet4Address findBestIpv4(@NonNull NetworkInterface nif) {
        Inet4Address fallback = null;
        for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
            if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                if (addr.isSiteLocalAddress()) {
                    return (Inet4Address) addr;
                }
                if (fallback == null) {
                    fallback = (Inet4Address) addr;
                }
            }
        }
        return fallback;
    }

    @Nullable
    private static NetworkInterface findNetworkInterfaceByName(@NonNull String name) {
        if (name.isEmpty()) return null;
        try {
            return NetworkInterface.getByName(name);
        } catch (Exception e) {
            return null;
        }
    }

    @NonNull
    public static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }

    @NonNull
    public static String formatSpeed(long bytesPerSecond) {
        if (bytesPerSecond <= 0) return "0 B/s";
        return formatBytes(bytesPerSecond) + "/s";
    }
}
