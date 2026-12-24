# Multi Timer

Android app (Kotlin + Jetpack Compose / Material 3 UI, Rust timer engine
via JNI) that runs several named countdown timers at once, each with its
own colour, repeat count, pause/resume/+1 min, and expiry alert.

## Architecture

- `rust/core` — pure timer engine, no OS dependencies. Clocks are injected
  (`now_elapsed_ms` monotonic + `now_wall_ms` epoch), so all timing logic
  is covered by host unit tests (`cargo test`).
- `rust/ffi` — JNI bridge (`libmultitimer_ffi.so`). Contract is JSON
  strings in/out; errors return `{"error": "..."}`.
- `app/` — Kotlin app. Compose UI observes a `StateFlow` owned by
  `TimerRepository`, which is the single writer to the engine, the
  persisted snapshot (`filesDir/timers-state.json`), exact alarms
  (one per running timer), and the foreground ticker service
  (`specialUse` type, runs only while a timer is running).
- Expiry is authoritative via exact alarms (`USE_EXACT_ALARM`), so alerts
  fire in Doze/screen-off even if the service was killed. A boot receiver
  restores persisted state and re-arms alarms after reboot.

Home screen is a 2-column grid split into **Active** (running + paused)
and **Finished** sections. Finished timers stay in the app indefinitely
(persisted with the engine snapshot) as reusable templates: their card
shows the full duration and a **Run** button starts them again. They are
only removed by an explicit delete (card button or the notification's
Delete action).

## Build

CI is the source of truth (`.github/workflows/ci.yml`): Rust tests,
native libs via `cargo-ndk`, JVM tests, release APK signed with the
public AOSP test key, and GitHub Release upload on `v*` tags.

Local build (optional, not required):

```bash
rust/build-android.sh          # needs Rust + Android NDK + cargo-ndk
gradle wrapper --gradle-version 8.9   # once, if wrapper jar is absent
./gradlew :app:assembleDebug
```

## Updates (in-app updater)

From v1.2.0 the app can update itself from GitHub Releases:
on launch it silently checks (throttled to once per 24h) whether a newer
release exists; **Check for updates** in the top-bar menu forces a check.
When a newer version is offered, the app downloads the signed APK with a
progress dialog, verifies its SHA-256 against the `.sha256` asset
published by CI, then hands the file to the system installer via
FileProvider. The check resolves the latest tag via github.com's
release redirect (not `api.github.com`), so shared-IP API rate limits
(HTTP 403) cannot block it; release notes are fetched best-effort.
Update installs require the same signing key as the
currently installed app (the CI AOSP testkey) and Android's
"install unknown apps" permission for Multi Timer.

Users on v1.0.x/v1.1.x do not have the updater yet and must install
v1.2.0 manually once; automatic updates work from v1.2.0 onward.

## Release signing

Release APKs in CI are zipaligned and signed with the well-known AOSP
`testkey` (public keys, fetched from AOSP at build time). They install
and run normally but are **not** a production signing identity — anyone
holding the public testkey can produce updates for this signature, so
treat these builds as sideload/demo releases.
