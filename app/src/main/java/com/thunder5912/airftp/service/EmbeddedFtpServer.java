package com.thunder5912.airftp.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Lightweight, zero-dependency, RFC 959 + RFC 3659 embedded FTP server written in Java.
 * Tuned for VLC Player on Android TV (supports UTF-8, PASV, EPSV, MLSD, MLST, LIST,
 * SIZE, MDTM, and byte-range REST seeking for smooth video scrubbing).
 */
public class EmbeddedFtpServer {

    private static final int IO_BUFFER_SIZE = 64 * 1024;
    private static final int CONTROL_TIMEOUT_MS = 10 * 60 * 1000;
    private static final int DATA_ACCEPT_TIMEOUT_MS = 15 * 1000;

    public interface EventListener {
        void onLog(@NonNull FtpServerState.LogLevel level, @NonNull String message);
        void onClientsChanged(@NonNull List<FtpServerState.ClientSessionInfo> clients);
        void onBytesTransferred(long deltaBytes);
    }

    private final FtpServerConfig config;
    private final File canonicalRoot;
    private final Supplier<String> localIpSupplier;
    private final EventListener listener;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong totalBytes = new AtomicLong(0L);
    private final Set<ClientSession> sessions = ConcurrentHashMap.newKeySet();
    private final Map<String, FtpServerState.ClientSessionInfo> clientInfoMap = new ConcurrentHashMap<>();

    private volatile ServerSocket serverSocket;
    private volatile ExecutorService executor;
    private volatile Thread acceptThread;

    public EmbeddedFtpServer(
            @NonNull FtpServerConfig config,
            @NonNull Supplier<String> localIpSupplier,
            @NonNull EventListener listener
    ) throws IOException {
        this(config, config.rootScope.resolveDirectory(), localIpSupplier, listener);
    }

    public EmbeddedFtpServer(
            @NonNull FtpServerConfig config,
            @NonNull File rootDir,
            @NonNull Supplier<String> localIpSupplier,
            @NonNull EventListener listener
    ) throws IOException {
        this.config = config;
        this.canonicalRoot = rootDir.getCanonicalFile();
        this.localIpSupplier = localIpSupplier;
        this.listener = listener;
    }

    public int getPort() {
        ServerSocket ss = serverSocket;
        return ss != null ? ss.getLocalPort() : config.port;
    }

    @NonNull
    public String getRootPath() {
        return canonicalRoot.getAbsolutePath();
    }

    public boolean isRunning() {
        return running.get();
    }

    public long getTotalBytesTransferred() {
        return totalBytes.get();
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(config.port), 32);
            this.serverSocket = ss;
            this.executor = Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "AirFTP-Worker");
                t.setDaemon(true);
                return t;
            });

            listener.onLog(
                    FtpServerState.LogLevel.FTP,
                    "FTP server listening on port " + ss.getLocalPort() + " (" + canonicalRoot.getAbsolutePath() + ")"
            );

            acceptThread = new Thread(this::acceptLoop, "AirFTP-Accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
        } catch (IOException e) {
            running.set(false);
            closeQuietly(serverSocket);
            serverSocket = null;
            throw e;
        }
    }

    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        closeQuietly(serverSocket);
        serverSocket = null;

        for (ClientSession session : sessions) {
            session.forceClose();
        }
        sessions.clear();
        clientInfoMap.clear();
        notifyClients();

        ExecutorService exec = this.executor;
        this.executor = null;
        if (exec != null) {
            exec.shutdownNow();
        }
        Thread at = this.acceptThread;
        this.acceptThread = null;
        if (at != null) {
            at.interrupt();
        }
        listener.onLog(FtpServerState.LogLevel.FTP, "FTP server stopped cleanly");
    }

    private void acceptLoop() {
        while (running.get()) {
            ServerSocket ss = serverSocket;
            if (ss == null || ss.isClosed()) {
                break;
            }
            try {
                Socket clientSocket = ss.accept();
                if (!running.get()) {
                    closeQuietly(clientSocket);
                    break;
                }
                clientSocket.setTcpNoDelay(true);
                clientSocket.setSoTimeout(CONTROL_TIMEOUT_MS);
                ClientSession session = new ClientSession(clientSocket);
                sessions.add(session);
                ExecutorService exec = executor;
                if (exec != null && !exec.isShutdown()) {
                    exec.execute(session);
                } else {
                    sessions.remove(session);
                    closeQuietly(clientSocket);
                }
            } catch (IOException e) {
                if (running.get()) {
                    listener.onLog(FtpServerState.LogLevel.ERROR, "Accept error: " + e.getMessage());
                }
            }
        }
    }

    private void notifyClients() {
        List<FtpServerState.ClientSessionInfo> snapshot = new ArrayList<>(clientInfoMap.values());
        snapshot.sort(Comparator.comparingLong(c -> c.connectedAtMillis));
        listener.onClientsChanged(snapshot);
    }

    private void recordTransfer(long bytes) {
        if (bytes > 0) {
            totalBytes.addAndGet(bytes);
            listener.onBytesTransferred(bytes);
        }
    }

    @Nullable
    private File resolveSafePath(@NonNull String currentVirtualDir, @Nullable String arg) {
        try {
            String candidate;
            if (arg == null || arg.trim().isEmpty()) {
                candidate = currentVirtualDir;
            } else {
                String trimmed = arg.replace('\\', '/').trim();
                if (trimmed.startsWith("/")) {
                    candidate = trimmed;
                } else {
                    candidate = currentVirtualDir.endsWith("/")
                            ? currentVirtualDir + trimmed
                            : currentVirtualDir + "/" + trimmed;
                }
            }
            File resolved = new File(canonicalRoot, candidate).getCanonicalFile();
            String rootStr = canonicalRoot.getPath();
            String resStr = resolved.getPath();
            if (resStr.equals(rootStr) || resStr.startsWith(rootStr + File.separator)) {
                return resolved;
            }
            return null;
        } catch (IOException e) {
            return null;
        }
    }

    @NonNull
    private String toVirtualPath(@NonNull File canonicalFile) {
        String rootStr = canonicalRoot.getPath();
        String fileStr = canonicalFile.getPath();
        if (fileStr.equals(rootStr)) {
            return "/";
        }
        if (fileStr.startsWith(rootStr + File.separator)) {
            return fileStr.substring(rootStr.length()).replace(File.separatorChar, '/');
        }
        return "/";
    }

    private static void closeQuietly(@Nullable AutoCloseable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }

    private final class ClientSession implements Runnable {
        private final String sessionId = UUID.randomUUID().toString();
        private final Socket controlSocket;
        private final String remoteIp;
        private final long connectedAtMillis = System.currentTimeMillis();

        private PrintWriter writer;
        private BufferedReader reader;
        private volatile ServerSocket passiveServerSocket;
        private volatile InetSocketAddress activeDataAddress;
        private volatile Socket currentDataSocket;
        private volatile boolean closed = false;

        private boolean authenticated = false;
        private String pendingUser = null;
        private String loggedInUser = "guest";
        private String currentDir = "/";
        private long restOffset = 0L;
        private boolean binaryMode = true;
        private File renameFromFile = null;

        ClientSession(@NonNull Socket controlSocket) {
            this.controlSocket = controlSocket;
            InetAddress addr = controlSocket.getInetAddress();
            this.remoteIp = addr != null ? addr.getHostAddress() : "unknown";
        }

        @Override
        public void run() {
            try {
                reader = new BufferedReader(new InputStreamReader(controlSocket.getInputStream(), StandardCharsets.UTF_8));
                writer = new PrintWriter(new OutputStreamWriter(controlSocket.getOutputStream(), StandardCharsets.UTF_8), false);

                updateInfo("Connected");
                listener.onLog(FtpServerState.LogLevel.FTP, "Client connected: " + remoteIp);
                sendReply(220, "AirFTP ready (" + config.serverName + ")");

                String line;
                while (running.get() && !closed && (line = reader.readLine()) != null) {
                    handleCommand(line);
                }
            } catch (IOException ignored) {
                // Normal disconnect or timeout
            } finally {
                forceClose();
                sessions.remove(this);
                clientInfoMap.remove(sessionId);
                notifyClients();
                listener.onLog(FtpServerState.LogLevel.FTP, "Client disconnected: " + remoteIp);
            }
        }

        void forceClose() {
            closed = true;
            closeQuietly(currentDataSocket);
            currentDataSocket = null;
            closeQuietly(passiveServerSocket);
            passiveServerSocket = null;
            closeQuietly(controlSocket);
        }

        private void updateInfo(@NonNull String action) {
            clientInfoMap.put(
                    sessionId,
                    new FtpServerState.ClientSessionInfo(sessionId, remoteIp, loggedInUser, action, connectedAtMillis)
            );
            notifyClients();
        }

        private void sendReply(int code, @NonNull String message) {
            PrintWriter w = writer;
            if (w != null && !closed) {
                w.print(code + " " + message + "\r\n");
                w.flush();
            }
        }

        private void sendMultiline(@NonNull String payload) {
            PrintWriter w = writer;
            if (w != null && !closed) {
                w.print(payload);
                w.flush();
            }
        }

        private void handleCommand(@NonNull String rawLine) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) return;

            int spaceIdx = trimmed.indexOf(' ');
            String cmd = (spaceIdx == -1 ? trimmed : trimmed.substring(0, spaceIdx)).toUpperCase(Locale.US);
            String arg = spaceIdx == -1 ? "" : trimmed.substring(spaceIdx + 1);

            switch (cmd) {
                case "USER":
                    handleUser(arg);
                    return;
                case "PASS":
                    handlePass(arg);
                    return;
                case "AUTH":
                    sendReply(502, "TLS not enabled on local Wi-Fi server");
                    return;
                case "SYST":
                    sendReply(215, "UNIX Type: L8");
                    return;
                case "FEAT":
                    sendMultiline(
                            "211-Extensions supported:\r\n" +
                                    " UTF8\r\n" +
                                    " SIZE\r\n" +
                                    " MDTM\r\n" +
                                    " MLST type*;size*;modify*;perm*;\r\n" +
                                    " MLSD\r\n" +
                                    " REST STREAM\r\n" +
                                    " PASV\r\n" +
                                    " EPSV\r\n" +
                                    "211 End\r\n"
                    );
                    return;
                case "OPTS":
                    if (arg.toUpperCase(Locale.US).startsWith("UTF8")) {
                        sendReply(200, "UTF8 mode enabled");
                    } else {
                        sendReply(200, "OK");
                    }
                    return;
                case "NOOP":
                    sendReply(200, "NOOP OK");
                    return;
                case "QUIT":
                    sendReply(221, "Goodbye");
                    closed = true;
                    return;
                default:
                    break;
            }

            if (!authenticated) {
                sendReply(530, "Please login with USER and PASS");
                return;
            }

            switch (cmd) {
                case "PWD":
                case "XPWD":
                    sendReply(257, "\"" + currentDir + "\" is current directory");
                    break;
                case "CWD":
                    handleCwd(arg);
                    break;
                case "CDUP":
                    handleCdup();
                    break;
                case "TYPE":
                    binaryMode = !arg.toUpperCase(Locale.US).startsWith("A");
                    sendReply(200, "Type set to " + (binaryMode ? "I" : "A"));
                    break;
                case "MODE":
                    sendReply(200, "MODE S OK");
                    break;
                case "STRU":
                    sendReply(200, "STRU F OK");
                    break;
                case "PASV":
                    handlePasv();
                    break;
                case "EPSV":
                    handleEpsv();
                    break;
                case "PORT":
                    handlePort(arg);
                    break;
                case "EPRT":
                    handleEprt(arg);
                    break;
                case "REST":
                    handleRest(arg);
                    break;
                case "SIZE":
                    handleSize(arg);
                    break;
                case "MDTM":
                    handleMdtm(arg);
                    break;
                case "LIST":
                    handleList(arg, false);
                    break;
                case "NLST":
                    handleList(arg, true);
                    break;
                case "MLSD":
                    handleMlsd(arg);
                    break;
                case "MLST":
                    handleMlst(arg);
                    break;
                case "RETR":
                    handleRetr(arg);
                    break;
                case "STOR":
                    handleStor(arg);
                    break;
                case "MKD":
                case "XMKD":
                    handleMkd(arg);
                    break;
                case "DELE":
                    handleDele(arg);
                    break;
                case "RMD":
                case "XRMD":
                    handleRmd(arg);
                    break;
                case "RNFR":
                    handleRnfr(arg);
                    break;
                case "RNTO":
                    handleRnto(arg);
                    break;
                case "ABOR":
                    closeQuietly(currentDataSocket);
                    currentDataSocket = null;
                    sendReply(226, "Abort successful");
                    break;
                default:
                    sendReply(502, "Command not implemented: " + cmd);
                    break;
            }
        }

        private void handleUser(@NonNull String userArg) {
            pendingUser = userArg.trim();
            if (config.anonymousAllowed && ("anonymous".equalsIgnoreCase(pendingUser) || pendingUser.isEmpty() || "ftp".equalsIgnoreCase(pendingUser))) {
                authenticated = true;
                loggedInUser = "anonymous";
                updateInfo("Browsing " + currentDir);
                sendReply(230, "Anonymous login OK");
            } else {
                sendReply(331, "Password required for " + pendingUser);
            }
        }

        private void handlePass(@NonNull String passArg) {
            if (authenticated) {
                sendReply(230, "Already logged in");
                return;
            }
            if (pendingUser == null) {
                sendReply(503, "Send USER first");
                return;
            }
            if (config.anonymousAllowed && ("anonymous".equalsIgnoreCase(pendingUser) || "ftp".equalsIgnoreCase(pendingUser))) {
                authenticated = true;
                loggedInUser = "anonymous";
                updateInfo("Browsing " + currentDir);
                sendReply(230, "Anonymous login OK");
                return;
            }
            if (config.username.equals(pendingUser) && config.password.equals(passArg)) {
                authenticated = true;
                loggedInUser = config.username;
                updateInfo("Browsing " + currentDir);
                listener.onLog(FtpServerState.LogLevel.FTP, "User authenticated: " + loggedInUser + " (" + remoteIp + ")");
                sendReply(230, "Login successful");
            } else {
                listener.onLog(FtpServerState.LogLevel.ERROR, "Auth failed for '" + pendingUser + "' from " + remoteIp);
                sendReply(530, "Invalid username or password");
            }
        }

        private void handleCwd(@NonNull String arg) {
            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.exists() || !target.isDirectory()) {
                sendReply(550, "Directory not found");
                return;
            }
            currentDir = toVirtualPath(target);
            updateInfo("Browsing " + currentDir);
            sendReply(250, "Directory changed to " + currentDir);
        }

        private void handleCdup() {
            if ("/".equals(currentDir)) {
                sendReply(250, "Already at root directory");
                return;
            }
            int lastSlash = currentDir.lastIndexOf('/');
            currentDir = lastSlash <= 0 ? "/" : currentDir.substring(0, lastSlash);
            updateInfo("Browsing " + currentDir);
            sendReply(250, "Directory changed to " + currentDir);
        }

        private void handlePasv() {
            closeQuietly(passiveServerSocket);
            activeDataAddress = null;
            try {
                ServerSocket ss = new ServerSocket(0);
                ss.setSoTimeout(DATA_ACCEPT_TIMEOUT_MS);
                passiveServerSocket = ss;
                int dataPort = ss.getLocalPort();
                String ip = resolveControlLocalIp();
                String[] octets = ip.split("\\.");
                if (octets.length != 4) {
                    octets = new String[]{"127", "0", "0", "1"};
                }
                int p1 = (dataPort >> 8) & 0xFF;
                int p2 = dataPort & 0xFF;
                sendReply(227, "Entering Passive Mode (" +
                        octets[0] + "," + octets[1] + "," + octets[2] + "," + octets[3] + "," + p1 + "," + p2 + ")");
            } catch (IOException e) {
                sendReply(425, "Unable to open passive data socket");
            }
        }

        private void handleEpsv() {
            closeQuietly(passiveServerSocket);
            activeDataAddress = null;
            try {
                ServerSocket ss = new ServerSocket(0);
                ss.setSoTimeout(DATA_ACCEPT_TIMEOUT_MS);
                passiveServerSocket = ss;
                sendReply(229, "Entering Extended Passive Mode (|||" + ss.getLocalPort() + "|)");
            } catch (IOException e) {
                sendReply(425, "Unable to open extended passive data socket");
            }
        }

        private void handlePort(@NonNull String arg) {
            closeQuietly(passiveServerSocket);
            passiveServerSocket = null;
            String[] parts = arg.split(",");
            if (parts.length != 6) {
                sendReply(501, "Invalid PORT syntax");
                return;
            }
            try {
                String ip = parts[0].trim() + "." + parts[1].trim() + "." + parts[2].trim() + "." + parts[3].trim();
                int port = (Integer.parseInt(parts[4].trim()) << 8) + Integer.parseInt(parts[5].trim());
                activeDataAddress = new InetSocketAddress(ip, port);
                sendReply(200, "PORT command successful");
            } catch (NumberFormatException e) {
                sendReply(501, "Invalid PORT numbers");
            }
        }

        private void handleEprt(@NonNull String arg) {
            closeQuietly(passiveServerSocket);
            passiveServerSocket = null;
            if (arg.length() < 5) {
                sendReply(501, "Invalid EPRT syntax");
                return;
            }
            String delim = arg.substring(0, 1);
            String[] parts = arg.substring(1).split(java.util.regex.Pattern.quote(delim));
            if (parts.length < 3) {
                sendReply(501, "Invalid EPRT syntax");
                return;
            }
            try {
                String ip = parts[1];
                int port = Integer.parseInt(parts[2]);
                activeDataAddress = new InetSocketAddress(ip, port);
                sendReply(200, "EPRT command successful");
            } catch (NumberFormatException e) {
                sendReply(501, "Invalid EPRT port");
            }
        }

        @NonNull
        private String resolveControlLocalIp() {
            InetAddress local = controlSocket.getLocalAddress();
            if (local instanceof Inet4Address && !local.isAnyLocalAddress() && !local.isLoopbackAddress()) {
                String host = local.getHostAddress();
                if (host != null) return host;
            }
            String fallback = localIpSupplier.get();
            return (fallback != null && !fallback.equals(NetworkUtils.NO_IP)) ? fallback : "127.0.0.1";
        }

        @Nullable
        private Socket openDataSocket() {
            try {
                ServerSocket ps = passiveServerSocket;
                if (ps != null) {
                    passiveServerSocket = null;
                    try {
                        Socket data = ps.accept();
                        data.setTcpNoDelay(true);
                        currentDataSocket = data;
                        return data;
                    } finally {
                        closeQuietly(ps);
                    }
                }
                InetSocketAddress target = activeDataAddress;
                activeDataAddress = null;
                if (target != null) {
                    Socket data = new Socket();
                    data.connect(target, DATA_ACCEPT_TIMEOUT_MS);
                    data.setTcpNoDelay(true);
                    currentDataSocket = data;
                    return data;
                }
            } catch (IOException e) {
                listener.onLog(FtpServerState.LogLevel.ERROR, "Data socket failed: " + e.getMessage());
            }
            return null;
        }

        private void handleRest(@NonNull String arg) {
            try {
                long offset = Long.parseLong(arg.trim());
                restOffset = Math.max(0L, offset);
                sendReply(350, "Restarting at " + restOffset);
            } catch (NumberFormatException e) {
                sendReply(501, "Invalid REST offset");
            }
        }

        private void handleSize(@NonNull String arg) {
            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.exists() || !target.isFile()) {
                sendReply(550, "File not found");
                return;
            }
            sendReply(213, String.valueOf(target.length()));
        }

        private void handleMdtm(@NonNull String arg) {
            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.exists()) {
                sendReply(550, "File not found");
                return;
            }
            SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
            fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            sendReply(213, fmt.format(new Date(target.lastModified())));
        }

        private void handleList(@NonNull String arg, boolean namesOnly) {
            // Strip optional flags like -la or -a sent by older clients
            String cleanArg = arg.trim();
            if (cleanArg.startsWith("-")) {
                int sp = cleanArg.indexOf(' ');
                cleanArg = sp == -1 ? "" : cleanArg.substring(sp + 1).trim();
            }
            File target = resolveSafePath(currentDir, cleanArg);
            if (target == null || !target.exists()) {
                sendReply(550, "Path not found");
                return;
            }

            sendReply(150, "Opening data connection for directory list");
            Socket data = openDataSocket();
            if (data == null) {
                sendReply(425, "Can't open data connection");
                return;
            }

            try (Socket s = data;
                 OutputStream os = new BufferedOutputStream(s.getOutputStream(), IO_BUFFER_SIZE)) {
                StringBuilder sb = new StringBuilder();
                File[] files = target.isDirectory() ? target.listFiles() : new File[]{target};
                if (files != null) {
                    java.util.Arrays.sort(files, (a, b) -> {
                        if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                        return a.getName().compareToIgnoreCase(b.getName());
                    });
                    for (File f : files) {
                        if (namesOnly) {
                            sb.append(f.getName()).append("\r\n");
                        } else {
                            sb.append(formatUnixListEntry(f)).append("\r\n");
                        }
                    }
                }
                byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
                os.write(bytes);
                os.flush();
                recordTransfer(bytes.length);
                sendReply(226, "Directory send OK");
            } catch (IOException e) {
                sendReply(426, "Transfer aborted");
            } finally {
                currentDataSocket = null;
            }
        }

        private void handleMlsd(@NonNull String arg) {
            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.exists() || !target.isDirectory()) {
                sendReply(550, "Directory not found");
                return;
            }
            sendReply(150, "Opening data connection for MLSD");
            Socket data = openDataSocket();
            if (data == null) {
                sendReply(425, "Can't open data connection");
                return;
            }
            try (Socket s = data;
                 OutputStream os = new BufferedOutputStream(s.getOutputStream(), IO_BUFFER_SIZE)) {
                StringBuilder sb = new StringBuilder();
                File[] files = target.listFiles();
                if (files != null) {
                    for (File f : files) {
                        sb.append(formatMlsxEntry(f)).append("\r\n");
                    }
                }
                byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
                os.write(bytes);
                os.flush();
                recordTransfer(bytes.length);
                sendReply(226, "MLSD completed");
            } catch (IOException e) {
                sendReply(426, "Transfer aborted");
            } finally {
                currentDataSocket = null;
            }
        }

        private void handleMlst(@NonNull String arg) {
            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.exists()) {
                sendReply(550, "File not found");
                return;
            }
            sendMultiline("250-Listing\r\n " + formatMlsxEntry(target) + "\r\n250 End\r\n");
        }

        private void handleRetr(@NonNull String arg) {
            long offset = restOffset;
            restOffset = 0L;

            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.exists() || !target.isFile()) {
                sendReply(550, "File not found");
                return;
            }
            sendReply(150, "Opening binary mode data connection for " + target.getName() + " (" + target.length() + " bytes)");
            Socket data = openDataSocket();
            if (data == null) {
                sendReply(425, "Can't open data connection");
                return;
            }

            updateInfo("Streaming " + target.getName());
            listener.onLog(
                    FtpServerState.LogLevel.FTP,
                    "Streaming " + target.getName() + (offset > 0 ? " (offset " + NetworkUtils.formatBytes(offset) + ")" : "")
            );

            try (Socket s = data;
                 OutputStream os = new BufferedOutputStream(s.getOutputStream(), IO_BUFFER_SIZE);
                 RandomAccessFile raf = new RandomAccessFile(target, "r")) {
                if (offset > 0 && offset < raf.length()) {
                    raf.seek(offset);
                }
                byte[] buffer = new byte[IO_BUFFER_SIZE];
                int read;
                while (running.get() && !closed && (read = raf.read(buffer)) != -1) {
                    os.write(buffer, 0, read);
                    recordTransfer(read);
                }
                os.flush();
                sendReply(226, "Transfer complete");
            } catch (IOException e) {
                sendReply(426, "Connection closed; transfer aborted");
            } finally {
                currentDataSocket = null;
                updateInfo("Browsing " + currentDir);
            }
        }

        private void handleStor(@NonNull String arg) {
            if (config.readOnly) {
                sendReply(550, "Server is in Read-Only mode");
                return;
            }
            File target = resolveSafePath(currentDir, arg);
            if (target == null || target.isDirectory()) {
                sendReply(550, "Invalid upload path");
                return;
            }
            sendReply(150, "Ready to receive " + target.getName());
            Socket data = openDataSocket();
            if (data == null) {
                sendReply(425, "Can't open data connection");
                return;
            }

            updateInfo("Uploading " + target.getName());
            listener.onLog(FtpServerState.LogLevel.FTP, "Receiving upload: " + target.getName());
            try (Socket s = data;
                 BufferedInputStream is = new BufferedInputStream(s.getInputStream(), IO_BUFFER_SIZE);
                 FileOutputStream fos = new FileOutputStream(target)) {
                byte[] buffer = new byte[IO_BUFFER_SIZE];
                int read;
                while (running.get() && !closed && (read = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, read);
                    recordTransfer(read);
                }
                fos.flush();
                sendReply(226, "Upload complete");
            } catch (IOException e) {
                sendReply(426, "Upload aborted");
            } finally {
                currentDataSocket = null;
                updateInfo("Browsing " + currentDir);
            }
        }

        private void handleMkd(@NonNull String arg) {
            if (config.readOnly) {
                sendReply(550, "Server is in Read-Only mode");
                return;
            }
            File target = resolveSafePath(currentDir, arg);
            if (target == null) {
                sendReply(550, "Invalid directory name");
                return;
            }
            if (target.mkdirs()) {
                sendReply(257, "\"" + toVirtualPath(target) + "\" created");
            } else {
                sendReply(550, "Could not create directory");
            }
        }

        private void handleDele(@NonNull String arg) {
            if (config.readOnly) {
                sendReply(550, "Server is in Read-Only mode");
                return;
            }
            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.isFile()) {
                sendReply(550, "File not found");
                return;
            }
            if (target.delete()) {
                sendReply(250, "File deleted");
            } else {
                sendReply(550, "Could not delete file");
            }
        }

        private void handleRmd(@NonNull String arg) {
            if (config.readOnly) {
                sendReply(550, "Server is in Read-Only mode");
                return;
            }
            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.isDirectory() || target.equals(canonicalRoot)) {
                sendReply(550, "Cannot remove directory");
                return;
            }
            if (target.delete()) {
                sendReply(250, "Directory removed");
            } else {
                sendReply(550, "Directory not empty or cannot remove");
            }
        }

        private void handleRnfr(@NonNull String arg) {
            if (config.readOnly) {
                sendReply(550, "Server is in Read-Only mode");
                return;
            }
            File target = resolveSafePath(currentDir, arg);
            if (target == null || !target.exists()) {
                sendReply(550, "Source not found");
                return;
            }
            renameFromFile = target;
            sendReply(350, "Ready for RNTO");
        }

        private void handleRnto(@NonNull String arg) {
            if (config.readOnly || renameFromFile == null) {
                sendReply(503, "Send RNFR first");
                return;
            }
            File dest = resolveSafePath(currentDir, arg);
            File src = renameFromFile;
            renameFromFile = null;
            if (dest == null) {
                sendReply(550, "Invalid destination");
                return;
            }
            if (src.renameTo(dest)) {
                sendReply(250, "Rename successful");
            } else {
                sendReply(550, "Rename failed");
            }
        }

        @NonNull
        private String formatUnixListEntry(@NonNull File file) {
            boolean isDir = file.isDirectory();
            String perms = isDir
                    ? (config.readOnly ? "dr-xr-xr-x" : "drwxr-xr-x")
                    : (config.readOnly ? "-r--r--r--" : "-rw-r--r--");
            long size = isDir ? 0L : file.length();
            long sixMonthsMs = 180L * 24L * 60L * 60L * 1000L;
            boolean isRecent = Math.abs(System.currentTimeMillis() - file.lastModified()) < sixMonthsMs;
            SimpleDateFormat fmt = new SimpleDateFormat(isRecent ? "MMM dd HH:mm" : "MMM dd  yyyy", Locale.US);
            String dateStr = fmt.format(new Date(file.lastModified()));
            return String.format(Locale.US, "%s 1 owner group %13d %s %s", perms, size, dateStr, file.getName());
        }

        @NonNull
        private String formatMlsxEntry(@NonNull File file) {
            boolean isDir = file.isDirectory();
            SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
            fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            String modify = fmt.format(new Date(file.lastModified()));
            String perm = isDir
                    ? (config.readOnly ? "el" : "elcmpdf")
                    : (config.readOnly ? "r" : "radfw");
            if (isDir) {
                return "type=dir;modify=" + modify + ";perm=" + perm + "; " + file.getName();
            }
            return "type=file;size=" + file.length() + ";modify=" + modify + ";perm=" + perm + "; " + file.getName();
        }
    }
}
