# FiberSocial — Source

## Build & Test

| Platform | Status | Guide |
|----------|--------|-------|
| [Android](platform/android/README.md) | Published on Google Play | [Build & Test](platform/android/README.md) |
| [iOS](platform/ios/README.md) | Published on the App Store | [Build & Test](platform/ios/README.md) |

The Gradle root is `platform/android/` (shared code lives in `common/` and is wired
in from there). See each platform's README for prerequisites and build steps, and
[`../CONTRIBUTING.md`](../CONTRIBUTING.md) for the contribution workflow.

## Tests

Run from this directory:

| Script | Runs |
|---|---|
| `./common/test.sh` | Shared-logic tests (JVM + Android unit tests), then the coverage gate against the latest `main` baseline |
| `./platform/android/test.sh` | Compose UI tests (Robolectric) and the Android app module's tests |

`./test.sh` in this directory runs both. iOS tests: see [the iOS README](platform/ios/README.md).
