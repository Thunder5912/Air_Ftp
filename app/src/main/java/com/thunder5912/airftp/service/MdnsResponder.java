package com.thunder5912.airftp.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pure-Java mDNS / DNS-SD responder (RFC 6762 / RFC 6763) bound directly to
 * 224.0.0.251:5353 on each active LAN & Mobile Hotspot (SoftAP) interface.
 *
 * Why this exists: Android's built-in NsdManager frequently ignores the hotspot
 * interface (ap0, swlan0, softap0, wlan1). Binding a MulticastSocket directly
 * to the hotspot interface guarantees VLC Player on Android TV can auto-discover
 * the phone even when the phone is the Wi-Fi hotspot itself.
 */
public final class MdnsResponder {

    public static final String MDNS_GROUP = "224.0.0.251";
    public static final int MDNS_PORT = 5353;
    public static final String SERVICE_TYPE = "_ftp._tcp.local";
    public static final String SERVICES_META = "_services._dns-sd._udp.local";

    private static final int TYPE_A = 1;
    private static final int TYPE_PTR = 12;
    private static final int TYPE_TXT = 16;
    private static final int TYPE_SRV = 33;
    private static final int TYPE_ANY = 255;

    private static final int CLASS_IN = 1;
    private static final int CLASS_IN_FLUSH = 0x8001;
    private static final int TTL_SERVICE = 120;
    private static final int TTL_HOST = 120;

    public interface LogCallback {
        void onLog(@NonNull FtpServerState.LogLevel level, @NonNull String message);
    }

    private final String instanceName;
    private final int ftpPort;
    private final String hostLabel;
    private final LogCallback logCallback;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final List<BoundInterfaceSocket> boundSockets = new ArrayList<>();
    private ScheduledExecutorService announcer;

    private static final class BoundInterfaceSocket {
        final MulticastSocket socket;
        final NetworkInterface networkInterface;
        final String ipv4;
        final String interfaceName;
        final NetworkUtils.NetworkMode mode;
        Thread listenerThread;

        BoundInterfaceSocket(
                MulticastSocket socket,
                NetworkInterface networkInterface,
                String ipv4,
                String interfaceName,
                NetworkUtils.NetworkMode mode
        ) {
            this.socket = socket;
            this.networkInterface = networkInterface;
            this.ipv4 = ipv4;
            this.interfaceName = interfaceName;
            this.mode = mode;
        }
    }

    public MdnsResponder(
            @NonNull String serviceName,
            int ftpPort,
            @NonNull LogCallback logCallback
    ) {
        this.instanceName = FtpServerConfig.sanitizeServiceName(serviceName);
        this.ftpPort = ftpPort;
        this.hostLabel = sanitizeHostLabel(this.instanceName);
        this.logCallback = logCallback;
    }

    public boolean isActive() {
        synchronized (boundSockets) {
            return running.get() && !boundSockets.isEmpty();
        }
    }

    public void start(@NonNull List<NetworkUtils.LanInterfaceInfo> interfaces) {
        stop();
        if (interfaces.isEmpty()) {
            return;
        }
        running.set(true);

        InetAddress group;
        try {
            group = InetAddress.getByName(MDNS_GROUP);
        } catch (IOException e) {
            running.set(false);
            return;
        }

        InetSocketAddress groupAddr = new InetSocketAddress(group, MDNS_PORT);

        synchronized (boundSockets) {
            for (NetworkUtils.LanInterfaceInfo info : interfaces) {
                NetworkInterface nif = info.networkInterface;
                if (nif == null) continue;
                try {
                    MulticastSocket socket = new MulticastSocket(null);
                    socket.setReuseAddress(true);
                    socket.setTimeToLive(255);
                    socket.setLoopbackMode(true);
                    socket.bind(new InetSocketAddress(MDNS_PORT));
                    socket.setNetworkInterface(nif);
                    socket.joinGroup(groupAddr, nif);

                    BoundInterfaceSocket bis = new BoundInterfaceSocket(
                            socket,
                            nif,
                            info.ipv4,
                            info.interfaceName,
                            info.mode
                    );
                    Thread t = new Thread(() -> listenLoop(bis, groupAddr), "AirFTP-mDNS-" + info.interfaceName);
                    t.setDaemon(true);
                    bis.listenerThread = t;
                    boundSockets.add(bis);
                    t.start();

                    logCallback.onLog(
                            FtpServerState.LogLevel.NSD,
                            info.mode.getLabel() + " mDNS active on " + info.interfaceName + " (" + info.ipv4 + ":" + ftpPort + ")"
                    );
                } catch (Exception e) {
                    logCallback.onLog(
                            FtpServerState.LogLevel.INFO,
                            "Direct mDNS skipped on " + info.interfaceName + ": " + e.getMessage()
                    );
                }
            }
        }

        if (!isActive()) {
            running.set(false);
            return;
        }

        // Send staggered startup announcements so VLC discovers the phone right away,
        // then refresh periodically every 45 seconds.
        announcer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "AirFTP-mDNS-Announce");
            t.setDaemon(true);
            return t;
        });
        announcer.schedule(() -> announceAll(groupAddr, TTL_SERVICE), 100, TimeUnit.MILLISECONDS);
        announcer.schedule(() -> announceAll(groupAddr, TTL_SERVICE), 750, TimeUnit.MILLISECONDS);
        announcer.schedule(() -> announceAll(groupAddr, TTL_SERVICE), 2000, TimeUnit.MILLISECONDS);
        announcer.scheduleAtFixedRate(() -> announceAll(groupAddr, TTL_SERVICE), 45, 45, TimeUnit.SECONDS);
    }

    public void stop() {
        if (!running.getAndSet(false)) {
            return;
        }
        ScheduledExecutorService exec = announcer;
        announcer = null;
        if (exec != null) {
            exec.shutdownNow();
        }

        InetAddress group = null;
        try {
            group = InetAddress.getByName(MDNS_GROUP);
        } catch (IOException ignored) {
        }
        InetSocketAddress groupAddr = group != null ? new InetSocketAddress(group, MDNS_PORT) : null;

        List<BoundInterfaceSocket> copy;
        synchronized (boundSockets) {
            copy = new ArrayList<>(boundSockets);
            boundSockets.clear();
        }

        for (BoundInterfaceSocket bis : copy) {
            if (groupAddr != null) {
                try {
                    // Send TTL=0 goodbye packet so TV VLC drops stale entries promptly
                    byte[] goodbye = buildServiceAnnouncementPacket(instanceName, hostLabel, bis.ipv4, ftpPort, 0);
                    bis.socket.send(new DatagramPacket(goodbye, goodbye.length, groupAddr));
                } catch (Exception ignored) {
                }
                try {
                    bis.socket.leaveGroup(groupAddr, bis.networkInterface);
                } catch (Exception ignored) {
                }
            }
            try {
                bis.socket.close();
            } catch (Exception ignored) {
            }
            if (bis.listenerThread != null) {
                bis.listenerThread.interrupt();
            }
        }
    }

    private void announceAll(@NonNull InetSocketAddress groupAddr, int ttl) {
        if (!running.get()) return;
        List<BoundInterfaceSocket> copy;
        synchronized (boundSockets) {
            copy = new ArrayList<>(boundSockets);
        }
        for (BoundInterfaceSocket bis : copy) {
            try {
                byte[] pkt = buildServiceAnnouncementPacket(instanceName, hostLabel, bis.ipv4, ftpPort, ttl);
                bis.socket.setNetworkInterface(bis.networkInterface);
                bis.socket.send(new DatagramPacket(pkt, pkt.length, groupAddr));
            } catch (IOException ignored) {
            }
        }
    }

    private void listenLoop(@NonNull BoundInterfaceSocket bis, @NonNull InetSocketAddress groupAddr) {
        byte[] buf = new byte[2048];
        while (running.get() && !bis.socket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                bis.socket.receive(packet);
                handleIncomingPacket(packet.getData(), packet.getLength(), bis, groupAddr);
            } catch (IOException e) {
                if (!running.get() || bis.socket.isClosed()) {
                    break;
                }
            }
        }
    }

    private void handleIncomingPacket(
            @NonNull byte[] data,
            int length,
            @NonNull BoundInterfaceSocket bis,
            @NonNull InetSocketAddress groupAddr
    ) {
        if (length < 12) return;
        int flags = ((data[2] & 0xFF) << 8) | (data[3] & 0xFF);
        // Ignore responses (QR bit set)
        if ((flags & 0x8000) != 0) return;
        int qdCount = ((data[4] & 0xFF) << 8) | (data[5] & 0xFF);
        if (qdCount <= 0 || qdCount > 32) return;

        int offset = 12;
        boolean wantsServiceMeta = false;
        boolean wantsFtpService = false;
        boolean wantsHostA = false;
        String fullInstance = (instanceName + "." + SERVICE_TYPE).toLowerCase(Locale.US);
        String fullHost = (hostLabel + ".local").toLowerCase(Locale.US);

        for (int i = 0; i < qdCount; i++) {
            DecodedName decoded = decodeName(data, length, offset);
            if (decoded == null || decoded.nextOffset + 4 > length) return;
            offset = decoded.nextOffset;
            int qType = ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
            offset += 4;

            String qName = decoded.name.toLowerCase(Locale.US);
            if (qName.equals(SERVICES_META) && (qType == TYPE_PTR || qType == TYPE_ANY)) {
                wantsServiceMeta = true;
            } else if ((qName.equals(SERVICE_TYPE) || qName.equals(fullInstance))
                    && (qType == TYPE_PTR || qType == TYPE_SRV || qType == TYPE_TXT || qType == TYPE_ANY)) {
                wantsFtpService = true;
            } else if (qName.equals(fullHost) && (qType == TYPE_A || qType == TYPE_ANY)) {
                wantsHostA = true;
            }
        }

        if (!wantsServiceMeta && !wantsFtpService && !wantsHostA) {
            return;
        }

        try {
            byte[] reply;
            if (wantsFtpService) {
                reply = buildServiceAnnouncementPacket(instanceName, hostLabel, bis.ipv4, ftpPort, TTL_SERVICE);
            } else if (wantsServiceMeta) {
                reply = buildServiceMetaResponse(TTL_SERVICE);
            } else {
                reply = buildHostAResponse(hostLabel, bis.ipv4, TTL_HOST);
            }
            bis.socket.setNetworkInterface(bis.networkInterface);
            bis.socket.send(new DatagramPacket(reply, reply.length, groupAddr));
        } catch (IOException ignored) {
        }
    }

    @NonNull
    static String sanitizeHostLabel(@NonNull String raw) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-') {
                sb.append(c);
            } else if (c == ' ' || c == '_') {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') {
                    sb.append('-');
                }
            }
        }
        String result = sb.toString().replaceAll("^-+|-+$", "");
        if (result.isEmpty()) {
            return "airftp-phone";
        }
        if (result.length() > 32) {
            result = result.substring(0, 32).replaceAll("-+$", "");
        }
        return result.isEmpty() ? "airftp-phone" : result;
    }

    /**
     * Builds a complete DNS-SD multicast response containing PTR + SRV + TXT + A records
     * so VLC discovers name, host, hotspot IP, and port in a single UDP datagram.
     */
    @NonNull
    static byte[] buildServiceAnnouncementPacket(
            @NonNull String instanceName,
            @NonNull String hostLabel,
            @NonNull String ipv4,
            int port,
            int ttl
    ) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(512);
        DataOutputStream dos = new DataOutputStream(baos);

        // Header: ID=0, Flags=0x8400 (Response + Authoritative), 0 questions, 4 answers
        dos.writeShort(0);
        dos.writeShort(0x8400);
        dos.writeShort(0); // QDCOUNT
        dos.writeShort(4); // ANCOUNT
        dos.writeShort(0); // NSCOUNT
        dos.writeShort(0); // ARCOUNT

        String fullInstance = instanceName + "." + SERVICE_TYPE;
        String fullHost = hostLabel + ".local";

        // 1. PTR: _ftp._tcp.local -> <instance>._ftp._tcp.local
        writeName(dos, SERVICE_TYPE);
        dos.writeShort(TYPE_PTR);
        dos.writeShort(CLASS_IN);
        dos.writeInt(ttl);
        byte[] ptrData = encodeNameBytes(fullInstance);
        dos.writeShort(ptrData.length);
        dos.write(ptrData);

        // 2. SRV: <instance>._ftp._tcp.local -> port & <host>.local
        writeName(dos, fullInstance);
        dos.writeShort(TYPE_SRV);
        dos.writeShort(CLASS_IN_FLUSH);
        dos.writeInt(ttl);
        byte[] targetHost = encodeNameBytes(fullHost);
        dos.writeShort(6 + targetHost.length);
        dos.writeShort(0); // priority
        dos.writeShort(0); // weight
        dos.writeShort(port);
        dos.write(targetHost);

        // 3. TXT: <instance>._ftp._tcp.local -> empty key/value descriptor
        writeName(dos, fullInstance);
        dos.writeShort(TYPE_TXT);
        dos.writeShort(CLASS_IN_FLUSH);
        dos.writeInt(ttl);
        byte[] txt = "path=/".getBytes(StandardCharsets.UTF_8);
        dos.writeShort(1 + txt.length);
        dos.writeByte(txt.length);
        dos.write(txt);

        // 4. A: <host>.local -> IPv4
        writeName(dos, fullHost);
        dos.writeShort(TYPE_A);
        dos.writeShort(CLASS_IN_FLUSH);
        dos.writeInt(ttl);
        dos.writeShort(4);
        dos.write(ipv4ToBytes(ipv4));

        dos.flush();
        return baos.toByteArray();
    }

    @NonNull
    static byte[] buildServiceMetaResponse(int ttl) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeShort(0);
        dos.writeShort(0x8400);
        dos.writeShort(0);
        dos.writeShort(1);
        dos.writeShort(0);
        dos.writeShort(0);

        writeName(dos, SERVICES_META);
        dos.writeShort(TYPE_PTR);
        dos.writeShort(CLASS_IN);
        dos.writeInt(ttl);
        byte[] ptrData = encodeNameBytes(SERVICE_TYPE);
        dos.writeShort(ptrData.length);
        dos.write(ptrData);

        dos.flush();
        return baos.toByteArray();
    }

    @NonNull
    static byte[] buildHostAResponse(@NonNull String hostLabel, @NonNull String ipv4, int ttl) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(96);
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeShort(0);
        dos.writeShort(0x8400);
        dos.writeShort(0);
        dos.writeShort(1);
        dos.writeShort(0);
        dos.writeShort(0);

        writeName(dos, hostLabel + ".local");
        dos.writeShort(TYPE_A);
        dos.writeShort(CLASS_IN_FLUSH);
        dos.writeInt(ttl);
        dos.writeShort(4);
        dos.write(ipv4ToBytes(ipv4));

        dos.flush();
        return baos.toByteArray();
    }

    @NonNull
    private static byte[] ipv4ToBytes(@NonNull String ipv4) throws IOException {
        InetAddress addr = InetAddress.getByName(ipv4);
        if (addr instanceof Inet4Address) {
            return addr.getAddress();
        }
        return new byte[]{127, 0, 0, 1};
    }

    @NonNull
    private static byte[] encodeNameBytes(@NonNull String fqdn) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        writeName(dos, fqdn);
        dos.flush();
        return baos.toByteArray();
    }

    private static void writeName(@NonNull DataOutputStream dos, @NonNull String fqdn) throws IOException {
        String clean = fqdn.endsWith(".") ? fqdn.substring(0, fqdn.length() - 1) : fqdn;
        String[] labels = clean.split("\\.");
        for (String label : labels) {
            if (label.isEmpty()) continue;
            byte[] bytes = label.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > 63) {
                dos.writeByte(63);
                dos.write(bytes, 0, 63);
            } else {
                dos.writeByte(bytes.length);
                dos.write(bytes);
            }
        }
        dos.writeByte(0);
    }

    static final class DecodedName {
        final String name;
        final int nextOffset;

        DecodedName(String name, int nextOffset) {
            this.name = name;
            this.nextOffset = nextOffset;
        }
    }

    @Nullable
    static DecodedName decodeName(@NonNull byte[] data, int length, int startOffset) {
        StringBuilder sb = new StringBuilder();
        int offset = startOffset;
        int endOffset = -1;
        int jumps = 0;

        while (offset < length) {
            int len = data[offset] & 0xFF;
            if (len == 0) {
                if (endOffset == -1) {
                    endOffset = offset + 1;
                }
                break;
            }
            if ((len & 0xC0) == 0xC0) {
                if (offset + 1 >= length || ++jumps > 10) return null;
                int ptr = ((len & 0x3F) << 8) | (data[offset + 1] & 0xFF);
                if (endOffset == -1) {
                    endOffset = offset + 2;
                }
                offset = ptr;
                continue;
            }
            offset++;
            if (offset + len > length) return null;
            if (sb.length() > 0) sb.append('.');
            sb.append(new String(data, offset, len, StandardCharsets.UTF_8));
            offset += len;
        }
        if (endOffset == -1) return null;
        return new DecodedName(sb.toString(), endOffset);
    }
}
