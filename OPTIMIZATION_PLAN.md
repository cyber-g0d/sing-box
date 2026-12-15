# SingBox TV - Optimization Plan for Xiaomi Box S 3rd Gen (Google TV)

## Current State Analysis

### ✅ Already Implemented
- Android TV app structure with Leanback launcher
- TV-optimized UI using `TelevisionScaffold` and Material3
- Dynamic routing logic (RouteListLoader + SingBoxConfig)
- WARP registration via Cloudflare API
- VpnService for no-root TUN interface
- Settings screen with URL input and update interval
- DataStore for persistent configuration
- Ruleset generation in sing-box PlainRuleSet format

### ❌ Missing / Needs Implementation

## Phase 1: Core Infrastructure (Critical)

### 1.1 Build sing-box for Android ARM32 (armv7a)
- Compile sing-box with `with_cloudflared` build tag
- Target: `android/arm` (Xiaomi Box S 3rd Gen is ARM32/armv7a)
- Place binary in `app/src/main/assets/singbox`
- Make executable on first run
- Note: Use GOARCH=arm GOARM=7 for 32-bit ARM

### 1.2 Add Android TV App Banner
- Required: 320x180 px banner for TV launcher
- Add to `res/drawable-xhdpi/banner.png` and variants

### 1.3 Fix Focus Handling for TV Remote
- Current `FocusCard` has hardcoded `isFocused = false`
- Implement proper focus management using `FocusRequester` and `onFocusChanged`
- Add visual feedback for focused elements (border, scale, elevation)

## Phase 2: Background Operations (High Priority)

### 2.1 WorkManager for Periodic List Refresh
- Schedule periodic work (configurable interval, min 15 min)
- Only run when VPN service is active
- Update ruleset file and trigger sing-box config reload
- Handle network failures gracefully with exponential backoff

### 2.2 Service Restart on Configuration Change
- When URL or interval changes in settings, restart VPN service
- Graceful stop/start with new configuration
- Show progress indicator during restart

### 2.3 Automatic Ruleset Reload (Hot Reload)
- Monitor ruleset file changes
- Trigger sing-box config reload without full service restart
- Use sing-box control API if available, otherwise restart process

## Phase 3: UX Improvements (High Priority)

### 3.1 VPN Permission Handling for TV
- System VPN dialog may not display properly on TV
- Add custom explanation screen before requesting permission
- Handle "Don't ask again" case with settings redirect

### 3.2 Error Handling & User Feedback
- Replace snackbar with TV-friendly dialogs (AlertDialog with focus)
- Add error screen for critical failures (binary missing, config invalid)
- Show sing-box logs in UI for debugging

### 3.3 Logging UI
- Add "Logs" screen accessible from main/status screen
- Show live log tail from sing-box process
- Filter by log level (debug, info, warn, error)

### 3.4 Proper Back Navigation
- Handle TV remote back button correctly
- Exit app confirmation on main screen
- Clear navigation stack on settings save

## Phase 4: Build & Dependencies (Medium Priority)

### 4.1 Update Dependencies
- Compose BOM to latest (2026.x)
- Kotlin to 2.0+
- AGP to 8.6+
- Material3 Adaptive for better TV layout

### 4.2 Build Configuration Fixes
- Update `compileSdk` to 35
- Add proper proguard rules for sing-box binary
- Configure signing for release builds

### 4.3 CI/CD Pipeline
- GitHub Actions workflow for building TV app
- Automated sing-box binary compilation
- APK/AAB artifact publishing

## Phase 5: Advanced Features (Nice to Have)

### 5.1 Multiple WARP Endpoints with Failover
- Already implemented in SingBoxConfig (multiple peers)
- Add health check and automatic failover

### 5.2 Per-App Routing (Split Tunneling)
- Add package list for include/exclude from VPN
- Use `include_package` / `exclude_package` in tun inbound

### 5.3 Remote Configuration
- Fetch settings from remote JSON (URL, interval, WARP keys)
- Useful for fleet management

### 5.4 Metrics & Statistics
- Traffic stats (RX/TX bytes)
- Connection count
- Latency to WARP endpoints

---

## Implementation Order

1. **Build sing-box binary** → Place in assets
2. **Add TV banner** → Required for Play Store / launcher
3. **Fix focus handling** → Core TV UX
4. **Implement WorkManager** → Auto-refresh
5. **Service restart on config change** → Settings apply
6. **VPN permission TV handling** → Reliability
7. **Logging UI** → Debugging
8. **Update dependencies** → Maintenance
9. **CI/CD** → Automation
10. **Advanced features** → Future

---

## Technical Details

### sing-box Build Command (ARM32 / armv7a)
```bash
# From sing-box root
GOOS=android GOARCH=arm GOARM=7 CGO_ENABLED=1 \
  CC=arm-linux-androideabi21-clang \
  CXX=arm-linux-androideabi21-clang++ \
  go build -tags with_cloudflared -o singbox_android_arm ./cmd/sing-box
```

### Alternative: Build via NDK (if clang not in PATH)
```bash
# Set up NDK toolchain path
export NDK_ROOT=/path/to/android-ndk-r26d
export TOOLCHAIN=$NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64
export CC=$TOOLCHAIN/bin/armv7a-linux-androideabi21-clang
export CXX=$TOOLCHAIN/bin/armv7a-linux-androideabi21-clang++

GOOS=android GOARCH=arm GOARM=7 CGO_ENABLED=1 \
  go build -tags with_cloudflared -o singbox_android_arm ./cmd/sing-box
```

### Required sing-box Features for TV
- `with_cloudflared` - WARP support
- `with_tun` - TUN inbound (default)
- `with_wireguard` - WARP WireGuard outbound
- `with_remote_ruleset` - Remote rule set support (built-in)

### Android TV Specifics
- minSdk 21 (Android 5.0) - but TV boxes usually run Android 9+
- targetSdk 35 (Android 15)
- Leanback launcher category: `android.intent.category.LEANBACK_LAUNCHER`
- Banner: 320x180, xhdpi (320x180), xxhdpi (480x270), xxxhdpi (640x360)
- No touchscreen required: `android.hardware.touchscreen` required="false"

---

## Known Issues to Fix

1. **Binary not found** - `ensureBinary()` will fail without assets/singbox
2. **FocusCard not working** - `isFocused` always false, no visual feedback
3. **No auto-refresh** - Manual only, no WorkManager
4. **Settings don't apply live** - Need service restart
5. **VPN permission dialog** - May not show on TV
6. **No exit handling** - Back button on main screen should confirm exit
7. **Old Compose BOM** - 2024.10.00, should update
8. **No app banner** - Won't show properly on TV launcher
9. **Log reading** - sing-box logs to file but no UI to view
10. **Process management** - No health check, no auto-restart on crash