# AirFTP

**AirFTP** turns your Android phone into a local Wi-Fi & Mobile Hotspot FTP server with automatic **mDNS / DNS-SD (`_ftp._tcp.`)** discovery—so **VLC Player on Android TV** (or any FTP client on the same network) can find and stream your phone's videos, photos, and music **without typing changing IP addresses**.

---

## Core Concept

Standard local FTP apps usually fail in two common living-room setups:

1. **Changing IP addresses on Wi-Fi:** DHCP frequently reassigns your phone's IP address, forcing you to re-type `ftp://192.168.x.x:2121` on your TV remote every time.
2. **Mobile Hotspot discovery gaps:** When your phone acts as the **Wi-Fi Hotspot** and your TV connects to it, Android's system `NsdManager` often ignores the SoftAP interface (`ap0`, `swlan0`, `softap0`, `wlan1`, `wlan2`), and `ConnectivityManager` hides it from standard Wi-Fi checks.

**AirFTP solves both with a dual-stack discovery architecture inside a persistent Foreground Service:**

```text
┌────────────────────────────────────────────────────────────────────┐
│                        Android Phone (AirFTP)                      │
│                                                                    │
│  Jetpack Compose UI (MainActivity / Broadcast / Settings / Log)    │
│                 ▲                                                  │
│                 │ live telemetry & logs (StateListener)            │
│                 ▼                                                  │
│  FtpNsdService (Persistent Foreground Service, dataSync)           │
│   ├── EmbeddedFtpServer (Java, RFC 959 + 3659, port 2121)          │
│   │     • 64 KB buffered streaming, REST byte-range seek (VLC)     │
│   │     • UTF-8, PASV/EPSV, MLSD/MLST/LIST, path-traversal guard   │
│   ├── NsdManager (_ftp._tcp.) ──────────────► Router Wi-Fi LAN     │
│   ├── MdnsResponder (224.0.0.251:5353) ─────► Hotspot + LAN IPs    │
│   ├── NetworkUtils (Wi-Fi / Hotspot / Ethernet detector)           │
│   └── MulticastLock + WakeLock (keeps discovery & streams alive)   │
└────────────────────────────────────────────────────────────────────┘
                               │
                     Same Wi-Fi or Hotspot
                               ▼
          ┌──────────────────────────────────────────┐
          │       Android TV · VLC Player            │
          │  Browse → Local Network → MyPhoneFiles   │
          └──────────────────────────────────────────┘
```

- **Zero-dependency embedded FTP server** written in pure Java—no heavy legacy jars or packaging conflicts, tuned specifically for VLC scrubbing/seeking (`REST` + `RandomAccessFile`).
- **Dual mDNS broadcast:** Registers via Android's built-in `NsdManager` *and* runs a direct pure-Java mDNS/DNS-SD responder (`MdnsResponder`) bound to `224.0.0.251:5353` on every active Wi-Fi and Mobile Hotspot interface.
- **Hotspot-aware IP resolution:** Automatically detects OEM SoftAP interfaces (`ap*`, `swlan*`, `softap*`, `wlan1`, `wlan2`, `tether*`) and common hotspot gateway subnets (`192.168.43.1`, `192.168.x.1`), listens to `WIFI_AP_STATE_CHANGED`, and polls periodically so the displayed endpoint always stays accurate.

---

## Key Features

- **One-Tap Start / Stop Broadcast:** Animated sonar status indicator with instant `ftp://<ip>:<port>` copy button and ongoing foreground notification (with a working **Stop** action).
- **Auto-Discovery for VLC on Android TV:** Broadcasts `_ftp._tcp.` with a customizable **Server Name** (default `MyPhoneFiles`).
- **Mobile Hotspot & Wi-Fi Support:** Automatically detects whether you are on **Hotspot**, **Wi-Fi**, or **Ethernet** and shows **AP mDNS** status when direct hotspot multicast is active.
- **Flexible Access & Safety Controls:**
  - Anonymous login (default for instant TV browsing) or optional Username / Password authentication.
  - **Read-Only Mode** toggle (enabled by default so TV clients cannot delete or overwrite files).
  - Quick **Shared Folder** scope selector: `All Storage`, `Movies`, `Download`, `DCIM`, or `Music`.
- **Customizable Port:** Defaults to unprivileged port `2121` (configurable `1024–65535`).
- **Background Reliability:** Holds `WifiManager.MulticastLock` and optional `PowerManager.WakeLock` (toggleable in Settings) so streaming continues when the screen turns off.
- **Live Activity & Diagnostics:** View connected client IPs, active actions, real-time transfer speed, total bytes streamed, and filterable monospace logs (`All`, `FTP`, `mDNS`, `Errors`).
- **Adaptive Material 3 UI:** Edge-to-edge layout supporting Light/Dark themes, phones (`NavigationBar`), and tablets/foldables (`NavigationRail`).

---

## Project Structure

```text
app/src/
├── main/
│   ├── AndroidManifest.xml                  # Permissions & Foreground Service declaration
│   ├── java/com/thunder5912/airftp/
│   │   ├── MainActivity.kt                  # Edge-to-edge host, adaptive nav & permission flows
│   │   ├── service/                         # Core Java server & discovery engine
│   │   │   ├── EmbeddedFtpServer.java       # Zero-dependency RFC 959/3659 FTP server
│   │   │   ├── FtpNsdService.java           # Foreground Service (FTP + NsdManager + mDNS)
│   │   │   ├── MdnsResponder.java           # Direct Hotspot/LAN mDNS responder (224.0.0.251:5353)
│   │   │   ├── NetworkUtils.java            # Wi-Fi / Hotspot / Ethernet interface detection
│   │   │   ├── FtpServerConfig.java         # Settings, sanitization & SharedPreferences
│   │   │   └── FtpServerState.java          # Immutable telemetry snapshot model
│   │   └── ui/
│   │       ├── AirFtpViewModel.kt           # State management & service bridge
│   │       ├── components/BroadcastHeroCard.kt
│   │       ├── screens/                     # BroadcastScreen, SettingsScreen, ActivityScreen
│   │       └── theme/                       # Material 3 colors, typography & shapes
│   └── res/                                 # Strings, adaptive icon, bundled fonts, themes
└── test/java/com/thunder5912/airftp/service/
    └── EmbeddedFtpServerTest.java           # Unit tests: FTP handshake, PASV/LIST, REST, hotspot & mDNS
```

---

## Tech Stack

- **Core Server & Service:** Java (`EmbeddedFtpServer`, `MdnsResponder`, `FtpNsdService`, `NetworkUtils`)
- **UI Layer:** Kotlin + Jetpack Compose + Material 3
- **Networking & Discovery:** `java.net.ServerSocket` / `MulticastSocket`, Android `NsdManager`, `ConnectivityManager`, `WifiManager.MulticastLock`
- **Typography:** Bundled local fonts (`Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono`)
- **Android SDK:** `minSdk 24` (Android 7.0+) · `targetSdk 37` · `compileSdk 37`

---

## Permissions Used

| Permission | Purpose |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Run the local FTP socket and read active Wi-Fi/Hotspot IP addresses |
| `CHANGE_WIFI_MULTICAST_STATE` | Acquire `MulticastLock` so Wi-Fi drivers do not drop mDNS packets |
| `WAKE_LOCK` | Keep streaming responsive while the screen is off |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Keep the FTP server and mDNS broadcast alive in the background |
| `POST_NOTIFICATIONS` *(Android 13+)* | Show the persistent service notification with Stop action |
| `MANAGE_EXTERNAL_STORAGE` *(Android 11+)* | Allow browsing and streaming chosen device storage folders over FTP |
| `READ_EXTERNAL_STORAGE` *(API ≤ 32)*, `WRITE_EXTERNAL_STORAGE` *(API ≤ 29)* | Legacy storage access fallback for older Android versions |

---

## How to Build & Run

### Prerequisites

- **Android Studio** (recent version with Gradle & JDK 11+ / JDK 17)
- A physical **Android phone** (recommended for testing real Wi-Fi / Mobile Hotspot mDNS discovery)
- An **Android TV**, laptop, or second device with **VLC Player** (or any FTP client)

### 1. Clone & Open

```bash
git clone <your-repo-url>
cd <repo-folder>
```

Open the folder in **Android Studio** and let Gradle sync.

### 2. Build & Install from Command Line (Optional)

```bash
# Run unit tests (FTP server handshake, PASV/LIST, REST seek, hotspot & mDNS packets)
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Install directly to a connected device
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 3. Run on Your Phone & Connect from Android TV (VLC)

#### Option A: Same Wi-Fi Router
1. Connect both your **phone** and **Android TV** to the same Wi-Fi network.
2. Open **AirFTP** and grant **All Files Access** (and **Notifications** on Android 13+) when prompted.
3. Choose a **Server Name** (e.g., `MyPhoneFiles`) and optional **Shared Folder** (`All Storage`, `Movies`, `Download`, etc.).
4. Tap **START**. Verify the badge shows **Wi-Fi** and mDNS shows **ACTIVE**.
5. On your Android TV, open **VLC** → **Browse** → **Local Network** → select **`MyPhoneFiles`**.

#### Option B: Phone Mobile Hotspot → TV Wi-Fi
1. Turn on your phone's **Mobile Hotspot** and connect your **Android TV** to it via Wi-Fi.
2. Open **AirFTP** (it automatically detects the hotspot interface and displays the **Hotspot** badge with your hotspot gateway IP, e.g., `192.168.43.1`).
3. Tap **START**. Verify the mDNS pill shows **AP mDNS**.
4. On your Android TV, open **VLC** → **Browse** → **Local Network** → select your server name.
   - *Tip:* If your phone or TV firmware blocks multicast packets on the hotspot, open **VLC** → **Browse** → **+** (Add Server) and enter the exact address shown in AirFTP (e.g., `ftp://192.168.43.1:2121`, Anonymous login).

### 4. Clean Shutdown

Tap **STOP** in AirFTP (or tap **Stop** directly on the persistent notification). The service cleanly:
- Sends TTL=0 mDNS goodbye packets
- Unregisters `NsdManager`
- Closes all active FTP client/data sockets and shuts down the worker pool
- Releases `MulticastLock` and `WakeLock`
- Removes the foreground notification

---

## Troubleshooting

- **TV doesn't see the server automatically on Hotspot:**
  - Make sure **Wi-Fi Multicast Lock** is enabled in **Settings**.
  - Check the **Activity** tab logs to confirm `Hotspot mDNS active on <interface> (<ip>:2121)`.
  - Some TV/router firmwares isolate AP clients or drop UDP multicast (`224.0.0.251:5353`). In that case, add the displayed `ftp://<ip>:2121` address once in VLC as a favorite.
- **VLC connects but folders look empty:**
  - Verify **All Files Access** is marked **Granted** in **Settings**.
  - Confirm the selected **Shared Folder** contains files.
- **Playback pauses when the phone screen locks:**
  - Ensure **Keep Wake Lock Active** is enabled in **Settings**, and disable aggressive OEM battery optimization for AirFTP if needed.
- **Port already in use:**
  - Open **Settings**, change **FTP Port** (e.g., `2122`), and tap **Restart Server to Apply Settings**.
 
  - ## Install & Auto-Update

[<img src="https://github.com/ImranR98/Obtainium/blob/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="60">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Thunder5912/Air_Ftp)

Or manually paste `https://github.com/Thunder5912/Air_Ftp` inside the Obtainium app.
