# Island (`com.mn.island`)

Ultra-lightweight **Kotlin + pure XML Views** floating capsule overlay for **Android 10–16** (`minSdk 29`, `targetSdk 35`), engineered for 4 GB RAM devices (`1600×720` LCD, waterdrop notch, 120 Hz display) with a hard steady-state memory budget under **40 MB Total PSS**.

## Highlights
- **Zero Jetpack Compose / Zero AppCompat / Zero bundled `.ttf` fonts**: Uses pure Android framework XML Views, `sans-serif-medium` with `fontFeatureSettings="tnum"`, and `androidx.dynamicanimation` (~35 KB) for interruptible 120 Hz spring motion.
- **Strict Visual Uniformity**: Every category (`CLOCK`, `RECORDING`, `MEDIA`, `NAV`, `COPY_GO`, `GENERIC`) reuses a single `overlay_island.xml` view hierarchy (`TYPE_ACCESSIBILITY_OVERLAY`) positioned directly beneath `safeInsetTop` so status bar icons and waterdrop notch touch zones are never blocked.
- **Layered Zero-Blur Obsidian Glass**: `#E80D0F12` fill + `1dp` top-to-bottom specular rim (`#38FFFFFF` → `#0DFFFFFF`) with category accents:
  - Clock: Amber `#FF9F0A`
  - Recording: Crimson `#FF453A` (Emerald `#34C759` for healthy/generic status dots)
  - Media: Violet `#A78BFA`
  - Nav & Copy & Go: Cyan `#38BDF8`
- **Instant-Apply `IslandPrefs` Toggles**: Disabled features skip all parsing inside `IslandNotifListener` immediately. Includes master switch, module toggles, Copy & Go sub-toggles (Phone, URL, Meeting/Event, 5s auto-dismiss), Gestures, and 120 Hz Spring Animations.
- **Release Optimization**: `isMinifyEnabled = true` and `isShrinkResources = true` with R8 rules in `app/proguard-rules.pro`.

## One-Time ADB Setup (No Root, No Shizuku)

Run once after installing the APK (over USB or Wireless Debugging):

```sh
sh scripts/grant_adb.sh
```

What the script performs:
1. Grants `WRITE_SECURE_SETTINGS` and `DUMP` (persist across reboots).
2. Enables `com.mn.island/.IslandNotifListener` via `cmd notification allow_listener`.
3. Safely merges `com.mn.island/.IslandAccessibilityService` into `enabled_accessibility_services` without clobbering existing services.
4. Applies maximum achievable non-root `lmkd` protection:
   - `dumpsys deviceidle whitelist +com.mn.island`
   - `cmd appops set com.mn.island RUN_IN_BACKGROUND allow`
   - `cmd appops set com.mn.island RUN_ANY_IN_BACKGROUND allow`
   - `am set-standby-bucket com.mn.island active`
5. Runs the verification checklist (`dumpsys meminfo com.mn.island`, `dumpsys activity oom`, `dumpsys activity services com.mn.island`, `logcat -b events -d -s lmkd`).
6. **Auto-closes ADB immediately** (`adb_wifi_enabled 0`, `adb_enabled 0`, `adb disconnect && adb kill-server`) so `adbd` is never left open.

## Realistic Non-Root & OEM Boundaries
- **Signature Permissions / `/system`**: ADB cannot grant `signature` permissions or inject into `/system`.
- **OriginOS / OEM Restrictions**: Vivo/iQOO OriginOS may throttle Accessibility or Notification Listener bindings after reboot even when present in `Settings.Secure`; `PermissionHealthChecker` flags this clearly as `Blocked` vs `Missing` vs `Granted`.
- **`lmkd` / `oom_score_adj`**: True `-1000`/`-800` writes to `/proc/<pid>/oom_score_adj` and `ro.lmk.*` overrides require root/kernel privileges. Non-root apps rely on the combined `specialUse` foreground service + bound `AccessibilityService` overlay + bound `NotificationListenerService` + `appops` + `active` standby bucket stack (`FOREGROUND_APP_ADJ` / `PERCEPTIBLE_APP_ADJ`).
- **Build SDK Note**: `minSdk = 29` and `targetSdk = 35` are configured as requested. The build container provides Android SDK 36/37 pre-installed, so `compileSdk` uses the installed SDK 37 platform.

## GitHub Actions Auto-Compile & Signing

`.github/workflows/build.yml` runs on every push/PR to `main`/`master` and manual dispatch:
- **Debug APK (`island-debug-apk`)**: Automatically restores gitignored `debug.keystore` from `debug.keystore.base64` (matching AI Studio debug builds) and runs `testDebugUnitTest` + `assembleDebug`.
- **Release APK (R8 minified & shrunk)**: Uses `app/build.gradle.kts` signing env vars (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`, alias `upload`). To produce production-signed release APKs, add these repository secrets in GitHub (**Settings → Secrets and variables → Actions**):
  - `KEYSTORE_BASE64`: Base64-encoded `my-upload-key.jks` (`base64 -w 0 my-upload-key.jks`)
  - `STORE_PASSWORD`: Keystore password
  - `KEY_PASSWORD`: Key password for alias `upload`
- If those secrets are not configured yet, CI still verifies R8 minification/shrinking with an ephemeral runner-only keystore (deleted immediately after build) and labels the artifact `island-release-ci-verify-only`.
