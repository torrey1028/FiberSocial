# Android — Build & Test

Run all commands here from `src/platform/android/`: **this directory is the Gradle
root for the whole project**, including the shared and iOS code.

## Prerequisites

- **JDK 17 or newer**
- **Android SDK** with platform **37.1** (`platform-tools` for `adb`). Android
  Studio installs these; or with command-line tools:
  `sdkmanager "platform-tools" "platforms;android-37.1"`
  (Gradle downloads build-tools as needed). Accept the SDK licences once with
  `sdkmanager --licenses`.
- Tell Gradle where the SDK is: export `ANDROID_HOME`, or put
  `sdk.dir=/path/to/Android/Sdk` in `local.properties`.
- Gradle itself: the wrapper (`./gradlew`) downloads 8.14.4 on first use.
  The first build also downloads the dependencies and toolchains, which takes several minutes.

## `local.properties`

`local.properties` is gitignored. A fresh checkout builds and runs the unit tests
without it (if `sdk.dir`/`ANDROID_HOME` is set), but to **log in** you need your own
Ravelry app credentials:

```properties
sdk.dir=/path/to/Android/Sdk
ravelry.client_id=YOUR_CLIENT_ID
ravelry.client_secret=YOUR_CLIENT_SECRET
```

Register the app at <https://www.ravelry.com/pro/developer> with the redirect URI
`fibersocial://auth/callback`; see [CONTRIBUTING.md](../../../CONTRIBUTING.md#logging-in-with-your-own-ravelry-app).
Changed the credentials after a build? Run `./gradlew clean` first. Never commit this file.

## Build

```bash
./gradlew assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Run it

**Emulator:** create an Android 8.0+ (API 26+) virtual device in Android Studio's
Device Manager, start it, then
`adb install -r app/build/outputs/apk/debug/app-debug.apk` (or run the `app` configuration
from Android Studio).

**Physical device:** enable Developer options and USB debugging, connect, check
`adb devices`, then `./deploy.sh` (builds the debug APK and installs it; `-d`
downgrade installs are handled).

Windows/WSL: install `usbipd` once (`winget install --interactive --exact dorssel.usbipd-win`
in an elevated PowerShell). Then run `attach-device.ps1` from an elevated PowerShell each time
you plug in.

**Debug builds are a separate app.** They use `applicationIdSuffix ".debug"`, so
`com.myhobbyislearning.fibersocial.debug` installs next to the Play Store version
rather than replacing it. The two share no data, so the debug build needs its own
Ravelry login. It's labelled "FiberSocial Debug" with a dark icon.

## Tests

From `src/` (not here), run `./common/test.sh` and `./platform/android/test.sh`;
see [`../../README.md`](../../README.md#tests). Directly:

```bash
./gradlew :composeApp:testAndroidHostTest :app:testDebugUnitTest   # UI + app tests
./gradlew :common:jvmTest                                         # shared logic, JVM only
```

## Baseline profile

`app/src/release/generated/baselineProfiles/baseline-prof.txt` (and `startup-prof.txt`) are committed, and
the normal release build packs them: no device and no extra step. The `perf` build type (start-up
measurements, `docs/planning/performance.md`) reads the same directory, so it packs the same profile;
the debug build has none. `profileinstaller` installs them on a sideloaded build.

The profile covers a cold start up to the first screen. The generator installs its own build
(`com.myhobbyislearning.fibersocial.profilegen`, so it never touches the store app or the debug build),
which starts with no login. The first screen it reaches is the login screen, so the profile holds the
process, Application, Activity, Compose and login start-up, and no feed or topic code. The generator
does not sign in.

To regenerate it, connect a phone (unlocked, USB or Wi-Fi debugging) and run
`./gradlew :app:generateReleaseBaselineProfile`. It needs a device: no CI job runs it. Commit the
changed files. To measure cold start with and without the profile:
`./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest` (`:baselineprofile`,
`StartupBenchmark`).

## Troubleshooting

| Problem | Fix |
|---|---|
| `SDK location not found` | Set `ANDROID_HOME` or `sdk.dir` in `local.properties` |
| Wrong JDK / `Unsupported class file` | Use JDK 17 or newer (`JAVA_HOME`) |
| Login fails with `invalid_client` | Missing credentials in `local.properties`; after adding them run `./gradlew clean` |
| App crashes on launch with Tink / `EncryptedSharedPreferences` errors | `adb shell pm clear com.myhobbyislearning.fibersocial.debug` (only for builds older than the self-heal fix; current builds recover on their own and just ask you to log in again) |
| Device not detected | `adb kill-server && adb start-server`; replug; on WSL re-run `attach-device.ps1` |
