# FOCUS OS — Architecture, feasibility, roadmap, test report

## 1. Feasibility verdicts (what Android actually allows)

| Feature | Verdict | How / limit |
|---|---|---|
| App discovery + classification | **Full** | `queryIntentActivities(LAUNCHER)` + manifest `<queries>`; no QUERY_ALL_PACKAGES (Play-restricted). Apps without a launcher icon are not listed. |
| Per-app usage + daily limits | **Full, ±seconds** | `UsageStatsManager.queryEvents` (ACTIVITY_RESUMED/PAUSED). Needs Usage Access. Event delivery is slightly delayed; PiP, split-screen and background audio are counted imprecisely. |
| Blocking an app at its limit | **Best-effort without Device Owner** | `AccessibilityService` sees `TYPE_WINDOW_STATE_CHANGED`, then sends the user Home and shows a block screen as an accessibility overlay. The blocked app can flash for a fraction of a second. Whether Samsung lets the overlay/launch reliably must be verified on-device. |
| Blocking that cannot be bypassed | **Needs Device Owner** | `DevicePolicyManager.setPackagesSuspended` makes the app un-launchable. See §4. |
| Manual Study sessions, persistence, reboot recovery | **Full** | Engine done and tested. Wall-clock forward jump *after a reboot* can still shorten a session (unavoidable without trusted time); in-boot clock changes are ignored. |
| Maximum mode "can't edit policies" | **Full** (inside the app) | Enforced by `SessionEngine.canEditPolicies`. |
| Maximum mode "can't open Settings / uninstall" | **Partial** | Accessibility can block the Settings package and installer UIs while a session runs. **Cannot stop** Safe Mode (disables all third-party apps), ADB, or a factory reset. Without Device Owner the app is uninstallable; the Maximum session just makes that harder, not impossible. |
| WhatsApp unrestricted, essentials, Discord allowance | **Full** (policy); enforcement follows the blocking verdict above | Tested at decision level. |
| Installation monitoring | **Partial** | Dynamic `PACKAGE_ADDED` receiver in the foreground service + periodic diff on boot/launch/WorkManager (manifest receivers don't reliably get it). *Blocking* installs needs Device Owner (`DISALLOW_INSTALL_APPS`); otherwise Maximum mode can only block installer UIs via Accessibility. |
| YouTube Guard, Approach A (official app) | **Fragile best-effort** | Accessibility can notice the Shorts tab/player and the Home feed by content-descriptions and view IDs, and press Back / jump to an approved view. YouTube changes those with app updates (and obfuscates IDs), so it needs re-testing per version. **Account switching cannot be reliably prevented** in the official app. No guarantee is made. |
| YouTube Guard, Approach B (own study player) | **Full, but different product** | YouTube Data API v3 + IFrame Player in a WebView. Use channel *uploads playlists* (`playlistItems.list`, 1 quota unit) instead of `search.list` (100 units) because quota is 10,000/day. Ads stay; no downloading; some videos disallow embedding. Subscriptions need OAuth (`youtube.readonly`) via Google's authorization APIs — never passwords. A personal "Testing"-status OAuth app is limited to listed test users and its refresh tokens expire after about 7 days, so expect to re-authorise weekly unless the app is verified. |
| AI Guard | **Package-level only** | Allow/block per app is exact. Telling "study with ChatGPT" from "game dev with ChatGPT" is not possible without reading conversations, which this app will not do. Strongest honest option: a controlled study WebView for approved AI sites; and block the other AI apps outright. |
| Browser rules | **Partial** | Best: own in-app study browser with a domain allowlist (full control) and block Chrome/Samsung Internet in Maximum. Otherwise Accessibility can read the URL bar (best effort). Chrome's managed `URLBlocklist` needs an MDM/Device Owner. Optional later: local `VpnService` DNS allowlist (traffic never leaves the phone). |
| Notifications, health checks | **Partial** | Samsung "sleeping apps"/battery optimisation can kill services. The enabled AccessibilityService is rebound by the system after boot and is the most durable component; the foreground service is for the countdown notification. |
| Play Store distribution | **Unlikely as-is** | Accessibility used for non-accessibility enforcement needs prominent disclosure and Play review; recommend sideloading for personal use. |

## 2. Modules and dependency graph

```
core           models, SeedCatalog, critical packages                 JVM-tested (via other suites)
policy-engine  PolicyEngine.decide(), LimitEditEngine                 JVM-tested (25)
session-engine SessionEngine (persisted, reboot-safe), PinHasher      JVM-tested (19)
usage-monitor  UsageAggregator, DayWindow, WarningPlanner             JVM-tested (13)
guard-rules    ChannelUrlParser, YouTubeGuardRules, BrowserRules      JVM-tested (13)
app            Compose UI, Room v2, Enforcer, SessionController,
               FocusAccessibilityService, EnforcementService, BootReceiver   NOT compiled
```
Policy priority (implemented and tested): 1 critical/emergency → 2 Maximum Settings lock → 3 WhatsApp exception / essential →
4 temporary block → 5 unknown app → 6 explicit Study permission and communication allowance → 7 category default → 8 Normal daily limit.
Study Mode never reads Normal limits.

**Editable limits:** every field of every app (category, essential, unrestricted-in-Study, daily limit on/off + minutes, Study access
Default/Allow/Timed/Block, per-session allowance) is editable from the Apps tab. Flow: edit → review/confirm screen → rules:
locked during a Maximum session; changes that give you MORE access wait out an optional cooldown (Settings, default 0 = instant);
tightening is always instant; everything is written to the change log; scheduled changes can be cancelled.

## 3. What is built
| Spec part | Status |
|---|---|
| App discovery, classification, persistence | Built (uncompiled UI) |
| Normal Mode limits, usage tracking, warnings (5 min / 1 min), limit-reached screen, daily reset hour | Built (uncompiled) |
| Study Mode: presets + custom, Standard/Maximum, countdown UI, persistence, reboot recovery, auto return to Normal, completion card, history | Built (engine tested; UI/service uncompiled) |
| Essential / WhatsApp exemption, Discord 5-min allowance | Built, decision logic tested |
| Cancel rules, recovery PIN, emergency wait, policy lock in Maximum | Built (engine tested) |
| YouTube Guard (official app): Shorts / Home / Trending / account-switch screens, best effort | Built, rules tested on synthetic data only; **real YouTube strings unverified** (diagnostics panel included) |
| Approved channels / playlists list | Built (stored + URL parsing). **Not enforced** inside the official app |
| YouTube Study player (Data API, Approach B) | **Not built** |
| AI Guard | Package-level allow/block (tested). No content-level control (not possible without reading conversations) |
| Browser allow/block list | Built (address-bar domain, best effort), rules tested |
| Install monitor | Built: live receiver + resync, history, unknown apps blocked in Study. Cannot block installs without Device Owner |
| Device Owner | Not built (documented in §4) |
| Statistics | Today per app + 7-day totals |
| Landscape tuning, custom launcher icon, instrumented tests | Not done |

## 4. Device Owner
Benefit: real suspension of apps, install blocking, managed Chrome rules, uninstall protection. Cost: on a phone already in use, provisioning normally means a **factory reset** (QR/NFC), or `adb shell dpm set-device-owner` which only succeeds on a device with no accounts and can be fiddly on Samsung/Knox. This app will never start a reset, and everything above works without it at "best-effort" strength. My recommendation: build and live with the non-DO version first; if bypassing is still a problem, Google Family Link with a parent as supervisor is a stronger, supported complement.

## 5. Test strategy
Layer 1 JVM unit tests for all decision logic (done, 70). Layer 2 on-device manual matrix on the Samsung phone for everything OS-dependent (below). Layer 3 (future) Android instrumented tests.

## 6. Test report
"PASS (logic)" = automated on a JVM with simulated inputs. Nothing below has run on a phone.

| # | Test | Status |
|---|---|---|
| 1 | Normal limit reached | PASS (logic). Real blocking: not run |
| 2 | Limit edited | PASS (logic: edit, cooldown, lock, log). Edit dialog: not run |
| 3 | Study started manually | PASS (logic). UI: not run |
| 4 | Countdown | PASS (logic) |
| 5 | WhatsApp unrestricted | PASS (logic) |
| 6 | Essentials bypass limits | PASS (logic) |
| 7 | Discord allowance expires | PASS (logic + usage aggregation). Live tracking: not run |
| 8 | Instagram blocked | PASS (logic) |
| 9 | Unknown app blocked | PASS (logic) |
| 10 | Approved study app available | PASS (logic) |
| 11 | Survives app restart | PASS (simulated). Room persistence: not run |
| 12 | Survives device restart | PASS (simulated reboot clocks). Real reboot: not run |
| 13 | Session expires | PASS (logic) |
| 14 | Returns to Normal | PASS (logic) |
| 15 | Accessibility revoked | NOT RUN (dashboard warning card is built) |
| 16 | Usage access revoked | NOT RUN (dashboard warning card is built) |
| 17 | Battery optimisation interferes | NOT RUN |
| 18 | Emergency functionality | PASS at decision level only; real emergency calling NOT tested |

Also passing (logic): usage aggregation edge cases, 4 AM reset days, warning thresholds, PIN hashing, channel URL parsing (incl. spoofed hosts), website allow/block matching, YouTube rule evaluation.

## 7. Decisions to confirm
1. Essential apps ignore Normal limits everywhere except WhatsApp (its optional limit works in Normal; Study always overrides).
2. Telegram 5 min / Gmail 10 min per study session; Discord 5.
3. Maximum blocks the Settings app; exits: recovery PIN, emergency wait (15 min), or session end.
4. Loosening cooldown defaults to 0 (instant) because you asked to edit freely; raise it in Settings if you want friction.
5. Seed package names are from memory; verify in the Apps tab.
6. Database v1 → v2 resets classifications once.

---

## V2 (supersedes sections 2, 3 and 6 above where they differ)

**Pattern:** MVVM. One `FocusViewModel` talks to the interfaces in `app/.../data/Repositories.kt`; screens never touch Room or Android services for state they can get from it. Manual dependency wiring in `FocusApp`.

**Modules:** `core`, `policy-engine`, `session-engine`, `usage-monitor`, `guard-rules` (unchanged role) and `config` (preferences, loosening rules, PIN rate limiting, accountability, AI hours, link checks). All but `app` are plain Kotlin and JVM-tested.

**Storage:** Room v3 (policies, sessions, session statistics, temporary time, logs), DataStore (preferences), a private SharedPreferences file for PIN hashes. No backup, no network permission. The v2→v3 migration has not been run against a real v2 database.

**Where later milestones plug in**
| Milestone | Seam |
|---|---|
| Restriction engine | `RestrictionPolicyRepository`, `PolicyContext`, `FocusAccessibilityService` |
| Study AI Gateway, FOCUS Think, local models | `AIConfigurationRepository.gatewayAvailable`, `ai/gateway` screen, `gatewaySubjects` |
| Study video player | `YouTubeConfigurationRepository.playerAvailable`, `youtube/environment` screen |
| Observer, camera, documents, Fire TV | New modules; nothing is collected for them today |

**Design system:** `ui/Theme.kt` (black and white, colour only for status, IBM Plex Sans, see `docs/licenses`), `ui/Components.kt`. The day ruler marks the self-study minimum; AI-assisted time is hatched.

**Choices to confirm**
1. A Maximum session can still be left without the PIN after the emergency wait (default 15 minutes), so nobody is locked out.
2. Self-study = session time − breaks − AI apps − communication apps. It is an estimate.
3. The AI daily allowance counts all use today, and is applied in Study Mode only.
4. Maximum blocks development, entertainment, social, games and download apps unless an app is explicitly allowed.
