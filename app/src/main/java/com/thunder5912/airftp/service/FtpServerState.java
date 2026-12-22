package com.thunder5912.airftp.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

/**
 * Immutable telemetry snapshot emitted by {@link FtpNsdService} to the UI.
 */
public final class FtpServerState {

    public enum ServerStatus {
        STOPPED,
        STARTING,
        RUNNING,
        ERROR
    }

    public enum NsdStatus {
        OFF,
        REGISTERING,
        REGISTERED,
        ERROR
    }

    public enum LogLevel {
        INFO,
        NSD,
        FTP,
        ERROR
    }

    public static final class ClientSessionInfo {
        public final String id;
        public final String remoteAddress;
        public final String username;
        public final String activeAction;
        public final long connectedAtMillis;

        public ClientSessionInfo(
                @NonNull String id,
                @NonNull String remoteAddress,
                @NonNull String username,
                @NonNull String activeAction,
                long connectedAtMillis
        ) {
            this.id = id;
            this.remoteAddress = remoteAddress;
            this.username = username;
            this.activeAction = activeAction;
            this.connectedAtMillis = connectedAtMillis;
        }
    }

    public static final class LogEntry {
        public final long id;
        public final long timestampMillis;
        public final LogLevel level;
        public final String message;

        public LogEntry(long id, long timestampMillis, @NonNull LogLevel level, @NonNull String message) {
            this.id = id;
            this.timestampMillis = timestampMillis;
            this.level = level;
            this.message = message;
        }
    }

    public final ServerStatus serverStatus;
    public final NsdStatus nsdStatus;
    public final String ipAddress;
    public final int port;
    public final String registeredServiceName;
    public final String rootPath;
    public final boolean isWifiConnected;
    public final NetworkUtils.NetworkMode networkMode;
    public final String networkInterfaceName;
    public final boolean hotspotMdnsActive;
    public final boolean multicastLockHeld;
    public final boolean wakeLockHeld;
    public final long totalBytesTransferred;
    public final long bytesPerSecond;
    public final long startedAtMillis;
    @Nullable
    public final String errorMessage;
    public final List<ClientSessionInfo> activeClients;
    public final List<LogEntry> logs;

    public FtpServerState(
            @NonNull ServerStatus serverStatus,
            @NonNull NsdStatus nsdStatus,
            @NonNull String ipAddress,
            int port,
            @NonNull String registeredServiceName,
            @NonNull String rootPath,
            boolean isWifiConnected,
            @NonNull NetworkUtils.NetworkMode networkMode,
            @NonNull String networkInterfaceName,
            boolean hotspotMdnsActive,
            boolean multicastLockHeld,
            boolean wakeLockHeld,
            long totalBytesTransferred,
            long bytesPerSecond,
            long startedAtMillis,
            @Nullable String errorMessage,
            @NonNull List<ClientSessionInfo> activeClients,
            @NonNull List<LogEntry> logs
    ) {
        this.serverStatus = serverStatus;
        this.nsdStatus = nsdStatus;
        this.ipAddress = ipAddress;
        this.port = port;
        this.registeredServiceName = registeredServiceName;
        this.rootPath = rootPath;
        this.isWifiConnected = isWifiConnected;
        this.networkMode = networkMode;
        this.networkInterfaceName = networkInterfaceName;
        this.hotspotMdnsActive = hotspotMdnsActive;
        this.multicastLockHeld = multicastLockHeld;
        this.wakeLockHeld = wakeLockHeld;
        this.totalBytesTransferred = totalBytesTransferred;
        this.bytesPerSecond = bytesPerSecond;
        this.startedAtMillis = startedAtMillis;
        this.errorMessage = errorMessage;
        this.activeClients = Collections.unmodifiableList(activeClients);
        this.logs = Collections.unmodifiableList(logs);
    }

    @NonNull
    public String getFtpUrl() {
        return "ftp://" + ipAddress + ":" + port;
    }

    @NonNull
    public static FtpServerState idle(
            @NonNull String ipAddress,
            int port,
            @NonNull String serviceName,
            @NonNull String rootPath,
            boolean isWifiConnected,
            @NonNull NetworkUtils.NetworkMode networkMode,
            @NonNull String networkInterfaceName,
            @NonNull List<LogEntry> logs
    ) {
        return new FtpServerState(
                ServerStatus.STOPPED,
                NsdStatus.OFF,
                ipAddress,
                port,
                serviceName,
                rootPath,
                isWifiConnected,
                networkMode,
                networkInterfaceName,
                false,
                false,
                false,
                0L,
                0L,
                0L,
                null,
                Collections.emptyList(),
                logs
        );
    }
}
