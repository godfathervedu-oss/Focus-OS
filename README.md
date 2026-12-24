# FOCUS OS 2.0 beta

A study-control app for Android 10 and later. This milestone is the interface and its foundations.

## Install
1. Build: push to `main` (or run the workflow by hand), open **Actions**, download `focusos-debug-apk`.
2. Install the APK. If an older FOCUS OS build is on the phone with a different signature, uninstall it first.
3. Complete setup. Let a parent or trusted person choose the PIN and keep the recovery code.
4. Grant the permissions from the checklist. If Accessibility is greyed out: App info, ⋮, **Allow restricted settings**.
5. Samsung: Settings, Battery, Background usage limits, **Never sleeping apps**, add FOCUS OS.

## What is real, and what is not
| Works | Best effort (needs permissions) | Not built yet |
|---|---|---|
| Timer, breaks, history, targets | Closing blocked apps | Study AI Gateway |
| App policies and daily limits | AI hours and daily allowance | Study video player |
| Admin PIN, lockout, recovery code | YouTube Shorts and feed detection | Grayscale switching, call timing |
| Onboarding, light and dark themes | Browser site rules | Uninstall protection, local AI, camera, Fire TV |

The PIN protects screens inside the app. It cannot stop uninstalling, safe mode or clearing app data.

## Tests
`./gradlew :policy-engine:runTests :session-engine:runTests :usage-monitor:runTests :guard-rules:runTests :config:runTests`

CI also runs `ci/emulator.sh`: onboarding, navigation, PIN change and PIN gate, restart persistence, a small screen,
and a check that an unreviewed app is closed during study. It has not been tested on a physical phone.

Design and architecture: `docs/ARCHITECTURE.md`.
