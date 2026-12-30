# ShizuPulse — Android Performance & Power Profile Manager (Shizuku)

**ShizuPulse** is a Kotlin + Jetpack Compose Android app that uses **Shizuku** (`dev.rikka.shizuku` `UserService` over AIDL) to tweak Android performance, refresh rate, thermal/power policies, and per-app standby/game modes **without root** (plus CPU governor & cluster clock caps when Shizuku runs with root).

## Features

- **Shizuku Privileged UserService (`IShizuShellService.aidl`)**:
  - Uses Shizuku v13 `UserServiceArgs` + `bindUserService` (UID 2000 ADB shell, or UID 0 if Shizuku runs as root) with bind timeout retry and automatic `ShizukuRemoteProcess` fallback (compatible with Shizuku, Shizuku-Next, Porter, and Stellar across Android 8–17).
  - Real-time status, permission request flow, and full shell command audit log.
- **One-Tap Power & Performance Profiles**:
  - **Eco Whisper**: Battery saver ON, 60 Hz cap, 0.5x animations, Cached Apps Freezer ON, 30s timeout.
  - **Balanced Daily**: Restores stock auto refresh rate, 1.0x animations, Adaptive Battery ON.
  - **Performance Pro**: Fixed Performance Mode ON (Android 11+), 120 Hz peak refresh, 0.5x animations.
  - **Turbo Gaming**: Fixed Performance Mode ON, 120 Hz lock, 0x animations, Freezer disabled, background app trim.
  - **Custom Profiles & Snapshot Restore**: Save current live device tweaks as reusable custom profiles and restore your original pre-tweak device snapshot anytime.
- **Granular System Tweaks**:
  - Battery Saver (`cmd power set-mode`), Fixed Performance Mode (`cmd power set-fixed-performance-mode-enabled`), Adaptive Battery.
  - Display Peak/Min Refresh Rate (`60 / 90 / 120 / 144 Hz / Auto`), Animation Scales (`0x / 0.5x / 1x / 1.5x`).
  - Cached Apps Freezer (`enabled / disabled / device_default`), Screen Timeout, Stay Awake While Charging, `am kill-all`.
- **Per-App Game Mode & Standby Bucket Tuner**:
  - Search installed user apps, set **Android Game Mode** (`cmd game mode`), and restrict/prioritize **App Standby Buckets** (`am set-standby-bucket` + `cmd appops`).
- **Live Device Telemetry**:
  - Battery charge %, temperature (°C), charging source, thermal throttling status (`dumpsys thermalservice`), RAM usage (`/proc/meminfo`), and live CPU core frequencies.
- **Localization & Themes**:
  - Material You 3 Light Theme & Obsidian Dark Theme, Auto Battery Saver threshold, JSON profile export/import, and **English + Portuguese (Brazil / `pt-BR`)** UI translations.

## Project Structure

- `app/src/main/aidl/com/shizu/power/IShizuShellService.aidl` — AIDL interface for Shizuku `UserService`
- `app/src/main/java/com/shizu/power/shizuku/` — `ShizukuShellService` & `ShizukuManager`
- `app/src/main/java/com/shizu/power/model/` — `PowerProfile`, presets, telemetry, and app items
- `app/src/main/java/com/shizu/power/engine/` — `TweakCommandBuilder` (command generation + parsers) & `ShizuEngine`
- `app/src/main/java/com/shizu/power/data/` — `ProfileRepository` & `PowerProfileCodec`
- `app/src/main/java/com/shizu/power/ui/` — `ShizuViewModel`, Material 3 light/dark/system themes, and 5 Compose screens (`Profiles`, `Tweaks`, `Apps`, `Logs`, `Settings`)
- `app/src/test/java/com/shizu/power/` — JVM unit tests (`TweakCommandBuilderTest`, `PowerProfileCodecTest`, `ShizukuConnectionStateTest`)

## Downloading & Building

1. Download signed APKs from **[GitHub Releases](https://github.com/aianime0012-coder/shizupulse/releases)** or open the cloned repository in **Android Studio** (Ladybug or newer) with JDK 17 and Android SDK 35.
2. Sync Gradle and build/install the debug APK (`Build > Build APK(s)` or `./gradlew assembleDebug`).
3. On your Android device (Android 8.0+ / API 26+):
   - Install and start **Shizuku** (via Wireless Debugging or `adb`).
   - Open **ShizuPulse**, tap **Authorize ShizuPulse**, and apply profiles or custom tweaks.
4. Run unit tests in Android Studio or via `./gradlew testDebugUnitTest`.

## License

Licensed under the **GNU General Public License v3.0** (`GPL-3.0-only`). See [LICENSE](LICENSE) for full terms.
