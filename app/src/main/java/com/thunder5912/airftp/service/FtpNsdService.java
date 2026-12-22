package com.thunder5912.airftp.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.thunder5912.airftp.MainActivity;
import com.thunder5912.airftp.R;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Persistent Foreground Service combining:
 * 1. Embedded Wi-Fi / Hotspot FTP Server ({@link EmbeddedFtpServer}) on port 2121 (configurable)
 * 2. Android system {@link NsdManager} registering "_ftp._tcp." for router Wi-Fi
 * 3. Direct pure-Java {@link MdnsResponder} bound to Mobile Hotspot / SoftAP interfaces (ap0, swlan0, wlan1)
 *    so VLC Player on Android TV can auto-discover the phone even when using mobile hotspot!
 * 4. Wi-Fi MulticastLock + optional partial WakeLock + Hotspot/Network change listeners
 */
public class FtpNsdService extends Service {

    public static final String ACTION_START = "com.thunder5912.airftp.airftp.action.START";
    public static final String ACTION_STOP = "com.thunder5912.airftp.airftp.action.STOP";
    public static final String SERVICE_TYPE_FTP = "_ftp._tcp.";
    private static final String ACTION_WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED";

    private static final String CHANNEL_ID = "airftp_broadcast_channel";
    private static final int NOTIFICATION_ID = 2121;
    private static final int MAX_LOG_ENTRIES = 200;

    public interface StateListener {
        void onStateChanged(@NonNull FtpServerState state);
    }

    private static final CopyOnWriteArraySet<StateListener> LISTENERS = new CopyOnWriteArraySet<>();
    private static final Deque<FtpServerState.LogEntry> LOG_BUFFER = new ArrayDeque<>();
    private static final AtomicLong LOG_ID_SEQ = new AtomicLong(1L);
    private static volatile FtpServerState currentState = null;

    private EmbeddedFtpServer ftpServer;
    private FtpServerConfig activeConfig;
    private NsdManager nsdManager;
    private NsdManager.RegistrationListener registrationListener;
    private final AtomicBoolean nsdRegistered = new AtomicBoolean(false);
    private MdnsResponder mdnsResponder;

    private WifiManager.MulticastLock multicastLock;
    private PowerManager.WakeLock wakeLock;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private BroadcastReceiver hotspotReceiver;
    private ScheduledExecutorService tickerExecutor;
    private final AtomicInteger tickCount = new AtomicInteger(0);

    private volatile FtpServerState.ServerStatus serverStatus = FtpServerState.ServerStatus.STOPPED;
    private volatile FtpServerState.NsdStatus systemNsdStatus = FtpServerState.NsdStatus.OFF;
    private volatile boolean hotspotMdnsActive = false;
    private volatile String currentIp = NetworkUtils.NO_IP;
    private volatile boolean isWifiConnected = false;
    private volatile NetworkUtils.NetworkMode networkMode = NetworkUtils.NetworkMode.NONE;
    private volatile String networkInterfaceName = "";
    private volatile List<NetworkUtils.LanInterfaceInfo> currentLanInterfaces = Collections.emptyList();
    private volatile String registeredName = FtpServerConfig.DEFAULT_SERVER_NAME;
    private volatile String errorMessage = null;
    private volatile long startedAtMillis = 0L;
    private volatile List<FtpServerState.ClientSessionInfo> activeClients = Collections.emptyList();
    private final AtomicLong bytesInLastSecond = new AtomicLong(0L);
    private volatile long currentSpeedBps = 0L;
    private volatile long totalBytes = 0L;

    public static void addListener(@NonNull StateListener listener) {
        LISTENERS.add(listener);
        FtpServerState snap = currentState;
        if (snap != null) {
            listener.onStateChanged(snap);
        }
    }

    public static void removeListener(@NonNull StateListener listener) {
        LISTENERS.remove(listener);
    }

    @NonNull
    public static FtpServerState getCurrentState(@NonNull Context context) {
        FtpServerState snap = currentState;
        if (snap != null && snap.serverStatus != FtpServerState.ServerStatus.STOPPED) {
            return snap;
        }
        FtpServerConfig cfg = FtpServerConfig.load(context);
        NetworkUtils.NetworkSnapshot net = NetworkUtils.getActiveNetworkSnapshot(context);
        List<FtpServerState.LogEntry> logsCopy;
        synchronized (LOG_BUFFER) {
            logsCopy = new ArrayList<>(LOG_BUFFER);
        }
        return FtpServerState.idle(
                net.ipv4,
                cfg.port,
                cfg.serverName,
                cfg.rootScope.resolveDirectory().getAbsolutePath(),
                net.isLanConnected,
                net.mode,
                net.interfaceName,
                logsCopy
        );
    }

    public static void clearLogs(@NonNull Context context) {
        synchronized (LOG_BUFFER) {
            LOG_BUFFER.clear();
        }
        FtpServerState snap = currentState;
        if (snap != null) {
            FtpServerState updated = new FtpServerState(
                    snap.serverStatus,
                    snap.nsdStatus,
                    snap.ipAddress,
                    snap.port,
                    snap.registeredServiceName,
                    snap.rootPath,
                    snap.isWifiConnected,
                    snap.networkMode,
                    snap.networkInterfaceName,
                    snap.hotspotMdnsActive,
                    snap.multicastLockHeld,
                    snap.wakeLockHeld,
                    snap.totalBytesTransferred,
                    snap.bytesPerSecond,
                    snap.startedAtMillis,
                    snap.errorMessage,
                    snap.activeClients,
                    Collections.emptyList()
            );
            currentState = updated;
            for (StateListener l : LISTENERS) {
                l.onStateChanged(updated);
            }
        } else {
            getCurrentState(context);
        }
    }

    public static void startService(@NonNull Context context) {
        Intent intent = new Intent(context, FtpNsdService.class);
        intent.setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stopService(@NonNull Context context) {
        Intent intent = new Intent(context, FtpNsdService.class);
        intent.setAction(ACTION_STOP);
        context.startService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nsdManager = (NsdManager) getSystemService(Context.NSD_SERVICE);
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action)) {
            appendLog(FtpServerState.LogLevel.INFO, "Stop requested by user");
            teardownEverything();
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }

        activeConfig = FtpServerConfig.load(this);
        registeredName = activeConfig.serverName;
        refreshNetworkInfo();
        startForegroundCompat(buildNotification("Starting server..."));

        startBroadcast();
        return START_STICKY;
    }

    private void startBroadcast() {
        teardownServerAndNsdOnly();

        activeConfig = FtpServerConfig.load(this);
        registeredName = activeConfig.serverName;
        errorMessage = null;
        serverStatus = FtpServerState.ServerStatus.STARTING;
        systemNsdStatus = FtpServerState.NsdStatus.OFF;
        hotspotMdnsActive = false;
        bytesInLastSecond.set(0L);
        currentSpeedBps = 0L;
        totalBytes = 0L;
        activeClients = Collections.emptyList();
        refreshNetworkInfo();
        emitState();

        if (!isWifiConnected || NetworkUtils.NO_IP.equals(currentIp)) {
            appendLog(FtpServerState.LogLevel.INFO, "No Wi-Fi or Hotspot IP detected yet; server will still listen on port " + activeConfig.port);
        } else {
            appendLog(
                    FtpServerState.LogLevel.INFO,
                    "Detected " + networkMode.getLabel() + " on " + networkInterfaceName + " (" + currentIp + ")"
            );
        }

        acquireLocks(activeConfig);

        try {
            ftpServer = new EmbeddedFtpServer(
                    activeConfig,
                    () -> {
                        NetworkUtils.NetworkSnapshot snap = NetworkUtils.getActiveNetworkSnapshot(this);
                        applyNetworkSnapshot(snap);
                        return currentIp;
                    },
                    new EmbeddedFtpServer.EventListener() {
                        @Override
                        public void onLog(@NonNull FtpServerState.LogLevel level, @NonNull String message) {
                            appendLog(level, message);
                            emitState();
                        }

                        @Override
                        public void onClientsChanged(@NonNull List<FtpServerState.ClientSessionInfo> clients) {
                            activeClients = clients;
                            emitState();
                            updateNotification();
                        }

                        @Override
                        public void onBytesTransferred(long deltaBytes) {
                            bytesInLastSecond.addAndGet(deltaBytes);
                            if (ftpServer != null) {
                                totalBytes = ftpServer.getTotalBytesTransferred();
                            }
                        }
                    }
            );
            ftpServer.start();
            serverStatus = FtpServerState.ServerStatus.RUNNING;
            startedAtMillis = System.currentTimeMillis();

            // 1. Start direct mDNS responder on ALL active LAN & Hotspot interfaces
            //    (fixes Android Hotspot auto-discovery for VLC on Android TV!)
            startDirectMdns(activeConfig.serverName, ftpServer.getPort());

            // 2. Also register with Android system NsdManager for standard router Wi-Fi
            registerNsdService(activeConfig.serverName, ftpServer.getPort());

            registerNetworkCallback();
            registerHotspotReceiver();
            startSpeedTicker();
            emitState();
            updateNotification();
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            serverStatus = FtpServerState.ServerStatus.ERROR;
            systemNsdStatus = FtpServerState.NsdStatus.ERROR;
            hotspotMdnsActive = false;
            errorMessage = "Failed to start FTP server on port " + activeConfig.port + ": " + msg;
            appendLog(FtpServerState.LogLevel.ERROR, errorMessage);
            releaseLocks();
            emitState();
            updateNotification();
        }
    }

    private void startDirectMdns(@NonNull String serviceName, int port) {
        stopDirectMdns();
        if (currentLanInterfaces.isEmpty()) {
            hotspotMdnsActive = false;
            return;
        }
        MdnsResponder responder = new MdnsResponder(serviceName, port, (level, message) -> {
            appendLog(level, message);
            emitState();
        });
        responder.start(currentLanInterfaces);
        mdnsResponder = responder;
        hotspotMdnsActive = responder.isActive();
    }

    private void stopDirectMdns() {
        MdnsResponder responder = mdnsResponder;
        mdnsResponder = null;
        hotspotMdnsActive = false;
        if (responder != null) {
            responder.stop();
        }
    }

    private void registerNsdService(@NonNull String serviceName, int port) {
        if (nsdManager == null) {
            systemNsdStatus = FtpServerState.NsdStatus.ERROR;
            emitState();
            return;
        }
        unregisterNsdService();

        systemNsdStatus = FtpServerState.NsdStatus.REGISTERING;
        emitState();

        NsdServiceInfo serviceInfo = new NsdServiceInfo();
        serviceInfo.setServiceName(serviceName);
        serviceInfo.setServiceType(SERVICE_TYPE_FTP);
        serviceInfo.setPort(port);

        registrationListener = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo info) {
                registeredName = info.getServiceName();
                nsdRegistered.set(true);
                systemNsdStatus = FtpServerState.NsdStatus.REGISTERED;
                appendLog(
                        FtpServerState.LogLevel.NSD,
                        "NSD registered: " + registeredName + "." + SERVICE_TYPE_FTP + " on port " + port
                );
                emitState();
                updateNotification();
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo info, int errorCode) {
                nsdRegistered.set(false);
                systemNsdStatus = FtpServerState.NsdStatus.ERROR;
                appendLog(
                        FtpServerState.LogLevel.INFO,
                        "System NSD skipped (code " + errorCode + "); direct mDNS responder handles Hotspot/LAN"
                );
                emitState();
                updateNotification();
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo info) {
                nsdRegistered.set(false);
                systemNsdStatus = FtpServerState.NsdStatus.OFF;
                emitState();
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo info, int errorCode) {
                nsdRegistered.set(false);
            }
        };

        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener);
        } catch (Exception e) {
            systemNsdStatus = FtpServerState.NsdStatus.ERROR;
            appendLog(FtpServerState.LogLevel.INFO, "System NSD unavailable: " + e.getMessage());
            emitState();
        }
    }

    private void unregisterNsdService() {
        NsdManager mgr = nsdManager;
        NsdManager.RegistrationListener listener = registrationListener;
        registrationListener = null;
        if (mgr != null && listener != null && nsdRegistered.getAndSet(false)) {
            try {
                mgr.unregisterService(listener);
            } catch (IllegalArgumentException ignored) {
            } catch (Exception e) {
                appendLog(FtpServerState.LogLevel.ERROR, "NSD teardown warning: " + e.getMessage());
            }
        }
        systemNsdStatus = FtpServerState.NsdStatus.OFF;
    }

    private void acquireLocks(@NonNull FtpServerConfig config) {
        if (config.multicastLockEnabled) {
            try {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    if (multicastLock == null) {
                        multicastLock = wm.createMulticastLock("AirFTP:mDNS");
                        multicastLock.setReferenceCounted(false);
                    }
                    if (!multicastLock.isHeld()) {
                        multicastLock.acquire();
                        appendLog(FtpServerState.LogLevel.NSD, "Wi-Fi MulticastLock acquired");
                    }
                }
            } catch (Exception e) {
                appendLog(FtpServerState.LogLevel.ERROR, "MulticastLock error: " + e.getMessage());
            }
        }

        if (config.keepWakeLock) {
            try {
                PowerManager pm = (PowerManager) getApplicationContext().getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    if (wakeLock == null) {
                        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AirFTP:WakeLock");
                        wakeLock.setReferenceCounted(false);
                    }
                    if (!wakeLock.isHeld()) {
                        wakeLock.acquire(6 * 60 * 60 * 1000L);
                    }
                }
            } catch (Exception e) {
                appendLog(FtpServerState.LogLevel.ERROR, "WakeLock error: " + e.getMessage());
            }
        }
    }

    private void releaseLocks() {
        try {
            if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
            }
        } catch (Exception ignored) {
        }
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    private void registerNetworkCallback() {
        if (connectivityManager == null || networkCallback != null) return;
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build();
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                handleNetworkChange();
            }

            @Override
            public void onLost(@NonNull Network network) {
                handleNetworkChange();
            }

            @Override
            public void onLinkPropertiesChanged(@NonNull Network network, @NonNull android.net.LinkProperties linkProperties) {
                handleNetworkChange();
            }
        };
        try {
            connectivityManager.registerNetworkCallback(request, networkCallback);
        } catch (Exception ignored) {
        }
    }

    private void unregisterNetworkCallback() {
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
            }
            networkCallback = null;
        }
    }

    private void registerHotspotReceiver() {
        if (hotspotReceiver != null) return;
        hotspotReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && ACTION_WIFI_AP_STATE_CHANGED.equals(intent.getAction())) {
                    handleNetworkChange();
                }
            }
        };
        try {
            IntentFilter filter = new IntentFilter(ACTION_WIFI_AP_STATE_CHANGED);
            ContextCompat.registerReceiver(this, hotspotReceiver, filter, ContextCompat.RECEIVER_EXPORTED);
        } catch (Exception ignored) {
            hotspotReceiver = null;
        }
    }

    private void unregisterHotspotReceiver() {
        if (hotspotReceiver != null) {
            try {
                unregisterReceiver(hotspotReceiver);
            } catch (Exception ignored) {
            }
            hotspotReceiver = null;
        }
    }

    private void handleNetworkChange() {
        String prevIp = currentIp;
        NetworkUtils.NetworkMode prevMode = networkMode;
        String prevIf = networkInterfaceName;
        int prevCount = currentLanInterfaces.size();

        refreshNetworkInfo();

        boolean changed = !prevIp.equals(currentIp)
                || prevMode != networkMode
                || !prevIf.equals(networkInterfaceName)
                || prevCount != currentLanInterfaces.size();

        if (changed) {
            appendLog(
                    FtpServerState.LogLevel.INFO,
                    "Network changed: " + networkMode.getLabel()
                            + (networkInterfaceName.isEmpty() ? "" : " (" + networkInterfaceName + ")")
                            + " · " + currentIp
            );
            if (serverStatus == FtpServerState.ServerStatus.RUNNING && ftpServer != null && activeConfig != null) {
                startDirectMdns(activeConfig.serverName, ftpServer.getPort());
                if (isWifiConnected) {
                    registerNsdService(activeConfig.serverName, ftpServer.getPort());
                }
            }
            emitState();
            updateNotification();
        }
    }

    private void refreshNetworkInfo() {
        NetworkUtils.NetworkSnapshot snap = NetworkUtils.getActiveNetworkSnapshot(this);
        applyNetworkSnapshot(snap);
    }

    private void applyNetworkSnapshot(@NonNull NetworkUtils.NetworkSnapshot snap) {
        currentIp = snap.ipv4;
        isWifiConnected = snap.isLanConnected;
        networkMode = snap.mode;
        networkInterfaceName = snap.interfaceName;
        currentLanInterfaces = snap.allLanInterfaces;
    }

    private void startSpeedTicker() {
        stopSpeedTicker();
        tickCount.set(0);
        tickerExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "AirFTP-Ticker");
            t.setDaemon(true);
            return t;
        });
        tickerExecutor.scheduleAtFixedRate(() -> {
            long speed = bytesInLastSecond.getAndSet(0L);
            boolean changed = (speed != currentSpeedBps);
            currentSpeedBps = speed;
            if (ftpServer != null) {
                long serverTotal = ftpServer.getTotalBytesTransferred();
                if (serverTotal != totalBytes) {
                    totalBytes = serverTotal;
                    changed = true;
                }
            }
            // Poll hotspot/LAN interfaces every 3 seconds so OEMs that suppress WIFI_AP_STATE_CHANGED still update cleanly
            if (tickCount.incrementAndGet() % 3 == 0) {
                handleNetworkChange();
            }
            if (changed) {
                emitState();
            }
        }, 1, 1, TimeUnit.SECONDS);
    }

    private void stopSpeedTicker() {
        ScheduledExecutorService exec = tickerExecutor;
        tickerExecutor = null;
        if (exec != null) {
            exec.shutdownNow();
        }
        currentSpeedBps = 0L;
        bytesInLastSecond.set(0L);
    }

    private void teardownServerAndNsdOnly() {
        stopSpeedTicker();
        unregisterNetworkCallback();
        unregisterHotspotReceiver();
        stopDirectMdns();
        unregisterNsdService();
        if (ftpServer != null) {
            ftpServer.stop();
            ftpServer = null;
        }
        releaseLocks();
    }

    private void teardownEverything() {
        teardownServerAndNsdOnly();
        serverStatus = FtpServerState.ServerStatus.STOPPED;
        systemNsdStatus = FtpServerState.NsdStatus.OFF;
        hotspotMdnsActive = false;
        activeClients = Collections.emptyList();
        startedAtMillis = 0L;
        emitState();
    }

    @NonNull
    private FtpServerState.NsdStatus computeEffectiveNsdStatus() {
        if (hotspotMdnsActive || systemNsdStatus == FtpServerState.NsdStatus.REGISTERED) {
            return FtpServerState.NsdStatus.REGISTERED;
        }
        if (systemNsdStatus == FtpServerState.NsdStatus.REGISTERING) {
            return FtpServerState.NsdStatus.REGISTERING;
        }
        if (systemNsdStatus == FtpServerState.NsdStatus.ERROR) {
            return FtpServerState.NsdStatus.ERROR;
        }
        return FtpServerState.NsdStatus.OFF;
    }

    private void emitState() {
        FtpServerConfig cfg = activeConfig != null ? activeConfig : FtpServerConfig.load(this);
        String root = ftpServer != null ? ftpServer.getRootPath() : cfg.rootScope.resolveDirectory().getAbsolutePath();
        int port = ftpServer != null ? ftpServer.getPort() : cfg.port;
        List<FtpServerState.LogEntry> logsCopy;
        synchronized (LOG_BUFFER) {
            logsCopy = new ArrayList<>(LOG_BUFFER);
        }
        FtpServerState snapshot = new FtpServerState(
                serverStatus,
                computeEffectiveNsdStatus(),
                currentIp,
                port,
                registeredName,
                root,
                isWifiConnected,
                networkMode,
                networkInterfaceName,
                hotspotMdnsActive,
                multicastLock != null && multicastLock.isHeld(),
                wakeLock != null && wakeLock.isHeld(),
                totalBytes,
                currentSpeedBps,
                startedAtMillis,
                errorMessage,
                new ArrayList<>(activeClients),
                logsCopy
        );
        currentState = snapshot;
        for (StateListener l : LISTENERS) {
            l.onStateChanged(snapshot);
        }
    }

    private void appendLog(@NonNull FtpServerState.LogLevel level, @NonNull String message) {
        synchronized (LOG_BUFFER) {
            LOG_BUFFER.addFirst(new FtpServerState.LogEntry(
                    LOG_ID_SEQ.getAndIncrement(),
                    System.currentTimeMillis(),
                    level,
                    message
            ));
            while (LOG_BUFFER.size() > MAX_LOG_ENTRIES) {
                LOG_BUFFER.removeLast();
            }
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription(getString(R.string.notification_channel_desc));
            channel.setShowBadge(false);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    @NonNull
    private Notification buildNotification(@NonNull String contentText) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPending = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent stopIntent = new Intent(this, FtpNsdService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this,
                1,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String title = serverStatus == FtpServerState.ServerStatus.RUNNING
                ? "AirFTP Live (" + networkMode.getLabel() + ") · " + registeredName
                : "AirFTP";

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_airftp)
                .setContentTitle(title)
                .setContentText(contentText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPending)
                .addAction(0, getString(R.string.action_stop), stopPending)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String text;
        if (serverStatus == FtpServerState.ServerStatus.RUNNING) {
            int port = ftpServer != null ? ftpServer.getPort() : 2121;
            int clients = activeClients.size();
            String clientSuffix = clients > 0 ? " · " + clients + " client" + (clients == 1 ? "" : "s") : "";
            text = "ftp://" + currentIp + ":" + port + " (" + networkMode.getLabel() + ")" + clientSuffix;
        } else if (serverStatus == FtpServerState.ServerStatus.ERROR) {
            text = errorMessage != null ? errorMessage : "Server error";
        } else {
            text = "Starting broadcast...";
        }
        nm.notify(NOTIFICATION_ID, buildNotification(text));
    }

    private void startForegroundCompat(@NonNull Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        teardownEverything();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
