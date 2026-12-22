package com.thunder5912.airftp.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class EmbeddedFtpServerTest {

    @Test
    public void sanitizeServiceName_stripsDotsAndControlChars() {
        assertEquals("MyPhoneFiles", FtpServerConfig.sanitizeServiceName("  ...  "));
        assertEquals("LivingRoomTV", FtpServerConfig.sanitizeServiceName("LivingRoom.TV\n"));
        assertEquals(48, FtpServerConfig.sanitizeServiceName("A".repeat(80)).length());
    }

    @Test
    public void clampPort_enforcesUnprivilegedRange() {
        assertEquals(2121, FtpServerConfig.clampPort(21));
        assertEquals(2121, FtpServerConfig.clampPort(70000));
        assertEquals(8021, FtpServerConfig.clampPort(8021));
    }

    @Test
    public void ftpServer_handlesAnonymousLoginListRestSeekAndPathTraversal() throws Exception {
        File tempDir = Files.createTempDirectory("airftp_test").toFile();
        File movieFile = new File(tempDir, "sample.txt");
        try (FileOutputStream fos = new FileOutputStream(movieFile)) {
            fos.write("0123456789ABCDEF".getBytes(StandardCharsets.UTF_8));
        }

        FtpServerConfig cfg = new FtpServerConfig(
                "TestServer",
                2121,
                true,
                "airftp",
                "",
                true,
                FtpServerConfig.RootScope.ALL,
                false,
                false
        );

        EmbeddedFtpServer server = new EmbeddedFtpServer(
                cfg,
                tempDir,
                () -> "127.0.0.1",
                new EmbeddedFtpServer.EventListener() {
                    @Override
                    public void onLog(FtpServerState.LogLevel level, String message) {}

                    @Override
                    public void onClientsChanged(List<FtpServerState.ClientSessionInfo> clients) {}

                    @Override
                    public void onBytesTransferred(long deltaBytes) {}
                }
        );

        // Bind to ephemeral free port by using reflection-free subclass? Use port 2121 directly,
        // or test with free ServerSocket fallback if needed.
        server.start();
        try (Socket control = new Socket("127.0.0.1", server.getPort())) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(control.getInputStream(), StandardCharsets.UTF_8));
            PrintWriter writer = new PrintWriter(new OutputStreamWriter(control.getOutputStream(), StandardCharsets.UTF_8), true);

            String greeting = reader.readLine();
            assertTrue(greeting.startsWith("220"));

            writer.print("USER anonymous\r\n");
            writer.flush();
            assertTrue(reader.readLine().startsWith("230"));

            writer.print("SYST\r\n");
            writer.flush();
            assertTrue(reader.readLine().startsWith("215"));

            writer.print("PWD\r\n");
            writer.flush();
            assertTrue(reader.readLine().contains("\"/\""));

            // Ensure path traversal outside root is rejected
            writer.print("CWD ../../etc\r\n");
            writer.flush();
            assertTrue(reader.readLine().startsWith("550"));

            // Ensure read-only blocks uploads
            writer.print("STOR evil.txt\r\n");
            writer.flush();
            assertTrue(reader.readLine().startsWith("550"));

            // Test PASV + LIST
            writer.print("PASV\r\n");
            writer.flush();
            String pasvResp = reader.readLine();
            assertTrue(pasvResp.startsWith("227"));
            int dataPort = parsePasvPort(pasvResp);
            writer.print("LIST\r\n");
            writer.flush();
            assertTrue(reader.readLine().startsWith("150"));
            String listing;
            try (Socket data = new Socket("127.0.0.1", dataPort)) {
                listing = readAllUtf8(data.getInputStream());
            }
            assertTrue(listing.contains("sample.txt"));
            assertTrue(reader.readLine().startsWith("226"));

            // Test REST byte-range seek + RETR
            writer.print("PASV\r\n");
            writer.flush();
            int retrPort = parsePasvPort(reader.readLine());
            writer.print("REST 10\r\n");
            writer.flush();
            assertTrue(reader.readLine().startsWith("350"));
            writer.print("RETR sample.txt\r\n");
            writer.flush();
            assertTrue(reader.readLine().startsWith("150"));
            String partial;
            try (Socket data = new Socket("127.0.0.1", retrPort)) {
                partial = readAllUtf8(data.getInputStream());
            }
            assertEquals("ABCDEF", partial);
            assertTrue(reader.readLine().startsWith("226"));

            writer.print("QUIT\r\n");
            writer.flush();
            assertTrue(reader.readLine().startsWith("221"));
        } finally {
            server.stop();
            assertFalse(server.isRunning());
            movieFile.delete();
            tempDir.delete();
        }
    }

    private static int parsePasvPort(String pasvLine) {
        Matcher m = Pattern.compile("\\((\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)\\)").matcher(pasvLine);
        assertTrue("Invalid PASV response: " + pasvLine, m.find());
        return (Integer.parseInt(m.group(5)) << 8) + Integer.parseInt(m.group(6));
    }

    private static String readAllUtf8(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = is.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toString(StandardCharsets.UTF_8.name());
    }

    @Test
    public void networkUtils_formatsBytesAndSpeed() {
        assertEquals("512 B", NetworkUtils.formatBytes(512));
        assertEquals("1.0 KB", NetworkUtils.formatBytes(1024));
        assertEquals("2.5 MB/s", NetworkUtils.formatSpeed((long) (2.5 * 1024 * 1024)));
        assertEquals("0 B/s", NetworkUtils.formatSpeed(0));
    }

    @Test
    public void networkUtils_classifiesHotspotInterfacesAcrossOems() {
        assertEquals(
                NetworkUtils.NetworkMode.HOTSPOT,
                NetworkUtils.classifyInterface("ap0", "192.168.43.1", null, null, null, false)
        );
        assertEquals(
                NetworkUtils.NetworkMode.HOTSPOT,
                NetworkUtils.classifyInterface("swlan0", "192.168.137.1", "192.168.1.25", "wlan0", null, false)
        );
        assertEquals(
                NetworkUtils.NetworkMode.HOTSPOT,
                NetworkUtils.classifyInterface("softap0", "10.0.0.1", null, null, null, false)
        );
        assertEquals(
                NetworkUtils.NetworkMode.HOTSPOT,
                NetworkUtils.classifyInterface("wlan1", "192.168.241.1", "192.168.1.10", "wlan0", null, false)
        );
        assertEquals(
                NetworkUtils.NetworkMode.HOTSPOT,
                NetworkUtils.classifyInterface("wlan0", "192.168.43.1", null, null, null, false)
        );
        assertEquals(
                NetworkUtils.NetworkMode.WIFI,
                NetworkUtils.classifyInterface("wlan0", "192.168.1.42", "192.168.1.42", "wlan0", null, false)
        );
        assertTrue(NetworkUtils.isIgnoredInterface("rmnet_data0"));
        assertTrue(NetworkUtils.isIgnoredInterface("ccmni1"));
        assertFalse(NetworkUtils.isIgnoredInterface("swlan0"));
    }

    @Test
    public void mdnsResponder_buildsValidDnsSdResponseForHotspotIp() throws Exception {
        byte[] packet = MdnsResponder.buildServiceAnnouncementPacket(
                "MyPhoneFiles",
                "myphonefiles",
                "192.168.43.1",
                2121,
                120
        );
        // Header: Flags = 0x8400 (authoritative response), ANCOUNT = 4 (PTR, SRV, TXT, A)
        int flags = ((packet[2] & 0xFF) << 8) | (packet[3] & 0xFF);
        int anCount = ((packet[6] & 0xFF) << 8) | (packet[7] & 0xFF);
        assertEquals(0x8400, flags);
        assertEquals(4, anCount);

        // First answer name decodes cleanly to _ftp._tcp.local
        MdnsResponder.DecodedName first = MdnsResponder.decodeName(packet, packet.length, 12);
        assertEquals("_ftp._tcp.local", first.name);

        // Last 4 bytes of packet are the IPv4 A record for 192.168.43.1
        int n = packet.length;
        assertEquals(192, packet[n - 4] & 0xFF);
        assertEquals(168, packet[n - 3] & 0xFF);
        assertEquals(43, packet[n - 2] & 0xFF);
        assertEquals(1, packet[n - 1] & 0xFF);

        // Host label sanitization
        assertEquals("my-phone-tv", MdnsResponder.sanitizeHostLabel("My Phone_TV!"));
    }
}
