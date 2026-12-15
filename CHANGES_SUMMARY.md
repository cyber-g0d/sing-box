# SingBox TV - Implementation Summary

## Overview
Optimized the existing Android TV app for Xiaomi Box S 3rd Gen (ARM32/armv7a) with Google TV. Implemented full dynamic routing via Cloudflare WARP with auto-refresh, proper TV UX, and production-ready features.

---

## ✅ Completed Features

### 1. Core Infrastructure
- **ARM32 Build Support**: Updated `build.gradle.kts` with `abiFilters.add("armeabi-v7a")` and multi-ABI splits
- **sing-box Binary Build Script**: Created `build_singbox_android.sh` for compiling sing-box with `with_cloudflared` tag for both ARM32 and ARM64
- **TV Banner**: Added `res/drawable/banner.xml` (320x180) for Leanback launcher
- **AndroidManifest**: Added `android:banner="@drawable/banner"` to main activity

### 2. Dynamic Routing (Already Working - Enhanced)
- **RouteListLoader**: Downloads address list from URL, parses domains/IP/CIDR, generates PlainRuleSet v5
- **SingBoxConfig**: Builds sing-box JSON config with:
  - TUN inbound (VpnService fd via SINGBOX_TUN_FD)
  - WireGuard outbound for WARP (with multiple peer endpoints for failover)
  - Direct outbound for non-matching traffic
  - Route rules: addresses in list → WARP, else → Direct
  - Local ruleset file reference
- **Automatic empty ruleset**: When list is empty/failed, creates empty ruleset → pure Direct routing

### 3. WARP Registration
- **WarpClient**: Generates X25519 keypair, registers with Cloudflare API (v0a2058)
- Stores: device private/public keys, server public key, endpoint, port, license, token
- One-click registration from UI

### 4. TV-Optimized UI (Compose + Material3 TV)
- **FocusCard**: Proper focus handling with visual feedback (border, elevation, color change)
- **FocusButton**: Focusable buttons with focus state styling for D-pad navigation
- **TvScreen**: Uses `TelevisionScaffold` with proper padding
- **MainScreen**: Status, VPN toggle, WARP register, list refresh, settings, logs navigation
- **SettingsScreen**: URL input (on-screen keyboard), interval picker (±15 min buttons), WARP status, restart VPN
- **LogScreen**: Real-time sing-box logs with auto-refresh toggle

### 5. Background Operations (WorkManager)
- **RefreshListWorker**: PeriodicWorkRequest (configurable interval, min 15 min)
  - Only runs when VPN service is active
  - Network constraint (requires connectivity)
  - Downloads list, updates ruleset, rewrites config, broadcasts restart signal
  - Exponential backoff on failure (Result.retry())
- **Automatic scheduling**: Starts when VPN enabled, cancels when VPN disabled
- **Interval update**: Reschedules when user changes interval in settings

### 6. Service Management
- **SingBoxVpnService**: 
  - VpnService creating TUN interface
  - Foreground notification
  - BroadcastReceiver for hot config reload ("com.singboxtv.app.RESTART_VPN")
  - Graceful start/stop with sing-box process management
- **SingBoxRunner**: 
  - Extracts binary from assets → filesDir, chmod +x
  - Generates config JSON, writes to filesDir
  - Launches sing-box with `run -c config.json`
  - Passes TUN fd via `SINGBOX_TUN_FD` env var
  - Captures stdout/stderr to log file

### 7. Data Persistence (DataStore)
- **AppConfig**: Preferences DataStore for:
  - Service running state
  - List URL
  - Update interval (ms)
  - WARP keys (private, public, server public, endpoint, port, license, token)
- Context reference for file directory access

### 8. Navigation & UX
- **MainActivity**: 
  - Compose Navigation with 3 screens: STATUS, SETTINGS, LOGS
  - Back button handling (double-tap to exit)
  - VPN permission request via system dialog
  - Loads list status on startup
- **Proper focus management**: All interactive elements focusable for remote control

### 9. Build Configuration
- **build.gradle.kts**: 
  - minSdk 21, targetSdk 35, compileSdk 35
  - Compose BOM 2024.10.00, Material3, TV Material/Foundation
  - WorkManager, DataStore, OkHttp, Kotlinx Serialization
  - ABI splits: armeabi-v7a, arm64-v8a (universal APK)
  - ProGuard rules for release
- **libs.versions.toml**: Centralized dependency versions
- **proguard-rules.pro**: Keeps sing-box integration classes

---

## 📁 File Structure (Key Files)

```
android-tv/
├── app/
│   ├── src/main/
│   │   ├── java/com/singboxtv/app/
│   │   │   ├── model/
│   │   │   │   ├── AppConfig.kt          # DataStore + constants
│   │   │   │   ├── RouteEntry.kt         # Domain/IP/CIDR sealed class
│   │   │   │   └── SingBoxConfig.kt      # sing-box JSON config builder
│   │   │   ├── network/
│   │   │   │   ├── JsonUtils.kt          # kotlinx-serialization JSON
│   │   │   │   ├── RouteListLoader.kt    # List download + ruleset gen
│   │   │   │   └── WarpClient.kt         # Cloudflare WARP registration
│   │   │   ├── service/
│   │   │   │   ├── SingBoxVpnService.kt  # VpnService + broadcast receiver
│   │   │   │   ├── SingBoxRunner.kt      # Binary extraction + process mgmt
│   │   │   │   ├── NotificationHelper.kt # Foreground notification
│   │   │   │   └── RefreshListWorker.kt  # WorkManager periodic refresh
│   │   │   ├── ui/
│   │   │   │   ├── MainActivity.kt       # Entry point, nav, VPN control
│   │   │   │   ├── MainScreen.kt         # Status screen with FocusButtons
│   │   │   │   ├── SettingsScreen.kt     # Settings with FocusButtons
│   │   │   │   ├── screen/LogScreen.kt   # Real-time logs
│   │   │   │   ├── theme/
│   │   │   │   │   ├── Color.kt          # TV color palette
│   │   │   │   │   ├── Theme.kt          # Material3 theme + FocusCard/Button
│   │   │   │   │   └── Type.kt           # Typography
│   │   │   │   └── nav/Routes.kt         # Navigation routes
│   │   ├── res/
│   │   │   ├── drawable/banner.xml       # TV launcher banner (320x180)
│   │   │   ├── drawable/ic_launcher.xml  # App icon
│   │   │   ├── mipmap-anydpi-v26/ic_launcher.xml
│   │   │   └── values/
│   │   │       ├── strings.xml           # All UI strings
│   │   │       ├── colors.xml
│   │   │       ├── dimens.xml
│   │   │       └── themes.xml
│   │   └── AndroidManifest.xml           # LEANBACK_LAUNCHER, VpnService, banner
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── build_singbox_android.sh             # sing-box compilation script
├── README.md                            # Full documentation
└── gradle/libs.versions.toml
```

---

## 🔧 Build Instructions

### 1. Build sing-box binary (ARM32 for Xiaomi Box S 3rd Gen)
```bash
cd /home/cyberg0d/Projects/singbox
# Requires Android NDK r26+ installed
./build_singbox_android.sh ~/Android/Sdk/ndk/26.1.10909125
```
This creates:
- `android-tv/app/src/main/assets/singbox` (ARM32 - primary)
- `android-tv/app/src/main/assets/singbox_arm` (ARM32)
- `android-tv/app/src/main/assets/singbox_arm64` (ARM64)

### 2. Build Android TV App
Open `android-tv` folder in **Android Studio** → Build → Build Bundle(s)/APK(s) → Build APK(s)

Or command line (requires Gradle):
```bash
cd /home/cyberg0d/Projects/singbox/android-tv
./gradlew assembleDebug
```

---

## 📱 Usage on Xiaomi Box S 3rd Gen

1. **Install APK** via ADB or USB
2. **Launch "SingBox TV"** from Google TV home screen
3. **Register WARP**: Press "Зарегистрировать WARP ключ" → wait for success
4. **Configure List URL**: Settings → enter URL (e.g., `https://example.com/list.txt`)
5. **Set Interval**: Use −15/+15 buttons (min 15 min)
6. **Start VPN**: Press "Включить" → allow VPN permission in system dialog
7. **Verify**: Status shows "Через WARP (N адрес(ов))" when list has entries
8. **Monitor**: Use "Логи" button to view sing-box output

---

## 🐛 Known Issues / TODOs

### High Priority
- [ ] Test on actual Xiaomi Box S 3rd Gen hardware
- [ ] Verify sing-box binary works with Android TUN fd passing (SINGBOX_TUN_FD)
- [ ] Test VPN permission dialog on Google TV (may need custom explanation screen)

### Medium Priority
- [ ] Add split tunneling (include/exclude package lists)
- [ ] Add per-app traffic stats
- [ ] Implement sing-box config hot-reload without process restart (SIGHUP)
- [ ] Add remote configuration support (fetch settings from URL)

### Low Priority
- [ ] Multiple WARP endpoint health checks + auto-failover
- [ ] DNS-over-HTTPS support in sing-box config
- [ ] Custom DNS server setting
- [ ] Export/import configuration

---

## 🔗 References
- [sing-box](https://github.com/SagerNet/sing-box) - Core proxy platform
- [sing-box-for-android](https://github.com/SagerNet/sing-box-for-android) - Reference Android implementation
- [Android TV App Development](https://developer.android.com/tv) - Official guide
- [Cloudflare WARP](https://developers.cloudflare.com/warp-client/) - WARP protocol details

---

## License
GPL v3 (inherits from sing-box)