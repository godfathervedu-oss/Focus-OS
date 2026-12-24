# FOCUS OS — v0.2 (Phase 3 + Study Mode + guards)

**Android code is written but has never been compiled** (the authoring sandbox had no Android SDK). The pure-Kotlin logic modules
are compiled and tested: **70/70 tests pass** (policy 25, session 19, usage 13, guard rules 13).

## Update your GitHub repo
Replace the repo contents with this folder's contents (keep the hidden `.github/workflows/build.yml`), commit, open **Actions**,
download the `focusos-debug-apk` artifact. If the build fails, send me the red error lines.
Installing over v0.1 keeps the app but **resets saved classifications once** (database v1 → v2); defaults are re-seeded.

## First run on the Samsung phone (enforcement is OFF until you do this)
1. Install the APK, open FOCUS OS, allow notifications.
2. Settings tab → **Usage access** → Fix → enable FOCUS OS.
3. Settings tab → **Accessibility** → Fix → Installed apps → FOCUS OS → On.
   If the switch is greyed out: App info → ⋮ → **Allow restricted settings**, then retry.
4. Settings → Battery → Background usage limits → **Never sleeping apps** → add FOCUS OS (and "Unrestricted" battery on the app page).
5. Settings tab → Recovery → set a PIN and give it to a parent.

## Run the logic tests yourself
`./gradlew :core:build :policy-engine:runTests :session-engine:runTests :usage-monitor:runTests :guard-rules:runTests`

See `docs/ARCHITECTURE.md` for feasibility, test report and remaining gaps.
