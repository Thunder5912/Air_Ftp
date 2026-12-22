package com.thunder5912.airftp.service;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import androidx.annotation.NonNull;

import java.io.File;

/**
 * Immutable configuration for the embedded Wi-Fi FTP server and mDNS/NSD broadcast.
 * Shared cleanly between the Java Foreground Service and Kotlin Jetpack Compose UI.
 */
public final class FtpServerConfig {

    public static final String PREFS_NAME = "airftp_prefs";
    public static final String DEFAULT_SERVER_NAME = "MyPhoneFiles";
    public static final int DEFAULT_PORT = 2121;
    public static final String DEFAULT_USERNAME = "airftp";

    private static final String KEY_SERVER_NAME = "server_name";
    private static final String KEY_PORT = "port";
    private static final String KEY_ANONYMOUS = "anonymous_allowed";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_PASSWORD = "password";
    private static final String KEY_READ_ONLY = "read_only";
    private static final String KEY_ROOT_SCOPE = "root_scope";
    private static final String KEY_WAKE_LOCK = "keep_wake_lock";
    private static final String KEY_MULTICAST_LOCK = "multicast_lock_enabled";
    private static final String KEY_THEME_MODE = "theme_mode";

    public enum RootScope {
        ALL("ALL", "All Storage", null),
        MOVIES("MOVIES", "Movies", Environment.DIRECTORY_MOVIES),
        DOWNLOAD("DOWNLOAD", "Download", Environment.DIRECTORY_DOWNLOADS),
        DCIM("DCIM", "DCIM", Environment.DIRECTORY_DCIM),
        MUSIC("MUSIC", "Music", Environment.DIRECTORY_MUSIC);

        private final String key;
        private final String label;
        private final String directoryName;

        RootScope(String key, String label, String directoryName) {
            this.key = key;
            this.label = label;
            this.directoryName = directoryName;
        }

        public String getKey() {
            return key;
        }

        public String getLabel() {
            return label;
        }

        @NonNull
        public File resolveDirectory() {
            File base = Environment.getExternalStorageDirectory();
            if (directoryName == null) {
                return base;
            }
            File target = new File(base, directoryName);
            if (!target.exists()) {
                return base;
            }
            return target;
        }

        @NonNull
        public static RootScope fromKey(String key) {
            if (key == null) return ALL;
            for (RootScope scope : values()) {
                if (scope.key.equalsIgnoreCase(key)) {
                    return scope;
                }
            }
            return ALL;
        }
    }

    public final String serverName;
    public final int port;
    public final boolean anonymousAllowed;
    public final String username;
    public final String password;
    public final boolean readOnly;
    public final RootScope rootScope;
    public final boolean keepWakeLock;
    public final boolean multicastLockEnabled;

    public FtpServerConfig(
            @NonNull String serverName,
            int port,
            boolean anonymousAllowed,
            @NonNull String username,
            @NonNull String password,
            boolean readOnly,
            @NonNull RootScope rootScope,
            boolean keepWakeLock,
            boolean multicastLockEnabled
    ) {
        this.serverName = sanitizeServiceName(serverName);
        this.port = clampPort(port);
        this.anonymousAllowed = anonymousAllowed;
        this.username = username.trim().isEmpty() ? DEFAULT_USERNAME : username.trim();
        this.password = password;
        this.readOnly = readOnly;
        this.rootScope = rootScope;
        this.keepWakeLock = keepWakeLock;
        this.multicastLockEnabled = multicastLockEnabled;
    }

    /**
     * mDNS / DNS-SD service instance names must be <= 63 UTF-8 bytes without control characters.
     */
    @NonNull
    public static String sanitizeServiceName(String raw) {
        if (raw == null) return DEFAULT_SERVER_NAME;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= 32 && c != 127 && c != '.') {
                sb.append(c);
            }
        }
        String cleaned = sb.toString().trim();
        if (cleaned.isEmpty()) {
            return DEFAULT_SERVER_NAME;
        }
        if (cleaned.length() > 48) {
            cleaned = cleaned.substring(0, 48).trim();
        }
        return cleaned;
    }

    public static int clampPort(int port) {
        if (port < 1024 || port > 65535) {
            return DEFAULT_PORT;
        }
        return port;
    }

    @NonNull
    public static FtpServerConfig load(@NonNull Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return new FtpServerConfig(
                prefs.getString(KEY_SERVER_NAME, DEFAULT_SERVER_NAME),
                prefs.getInt(KEY_PORT, DEFAULT_PORT),
                prefs.getBoolean(KEY_ANONYMOUS, true),
                prefs.getString(KEY_USERNAME, DEFAULT_USERNAME),
                prefs.getString(KEY_PASSWORD, ""),
                prefs.getBoolean(KEY_READ_ONLY, true),
                RootScope.fromKey(prefs.getString(KEY_ROOT_SCOPE, RootScope.ALL.getKey())),
                prefs.getBoolean(KEY_WAKE_LOCK, true),
                prefs.getBoolean(KEY_MULTICAST_LOCK, true)
        );
    }

    public void save(@NonNull Context context) {
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SERVER_NAME, serverName)
                .putInt(KEY_PORT, port)
                .putBoolean(KEY_ANONYMOUS, anonymousAllowed)
                .putString(KEY_USERNAME, username)
                .putString(KEY_PASSWORD, password)
                .putBoolean(KEY_READ_ONLY, readOnly)
                .putString(KEY_ROOT_SCOPE, rootScope.getKey())
                .putBoolean(KEY_WAKE_LOCK, keepWakeLock)
                .putBoolean(KEY_MULTICAST_LOCK, multicastLockEnabled)
                .apply();
    }

    public static boolean loadDarkThemeOverride(@NonNull Context context, boolean systemDefault) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!prefs.contains(KEY_THEME_MODE)) {
            return systemDefault;
        }
        return "DARK".equals(prefs.getString(KEY_THEME_MODE, "SYSTEM"));
    }

    public static void saveDarkTheme(@NonNull Context context, boolean dark) {
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_THEME_MODE, dark ? "DARK" : "LIGHT")
                .apply();
    }
}
