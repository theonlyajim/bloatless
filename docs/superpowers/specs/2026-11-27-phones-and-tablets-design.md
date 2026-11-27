# Bloatless for phones and tablets — design

Date: 2026-11-27. Status: approach A picked; this document awaits approval.

## Intent and the why

Ajim's parents' phones fill up with ads that pop up while they use the phone. The cause is mostly
adware apps and games that small grandchildren install: full-screen ads drawn over WhatsApp,
notification spam, hidden icons, sometimes APKs from outside the Play Store. The brand's own
bloat (Xiaomi msa, GetApps, Samsung Free...) adds to it. Ajim wants Bloatless to clean such a
phone or tablet the way it cleans a TV: over Wi-Fi from his own phone when he visits, and later
on the phone itself.

Success: after one visit, Mak's phone shows no more pop-up ads over other apps; Ajim can see
which app caused an ad and remove it in one tap; everything Bloatless changed can be put back.

## Goals (phase 1)

1. **Another phone or tablet over Wi-Fi**: Ajim's phone connects to the target with Android's
   *Wireless debugging* pairing code (Android 11+ on the target), then works on it like a TV.
2. **Who showed that ad?**: the app that was in front (or drawing over the screen) most recently,
   with when, over which app, its install date and source, hidden icon or not, and three actions.
3. **Suspicious apps**: a list of user-installed apps that draw over other apps, hide their
   launcher icon, were installed in the last 14 days, or came from outside the Play Store, each
   with the reasons and the same actions.
4. Actions on an app: **Switch off** (reversible, journaled, the default), **Remove**
   (uninstall; cannot be put back, says so and asks), **Stop drawing over apps**
   (SYSTEM_ALERT_WINDOW → ignore), **Mute** (its notifications off).
5. **Block ads** (the 1.0.9 feature) on the phone, unchanged.
6. **Apps from outside Play Store: blocked**: REQUEST_INSTALL_PACKAGES denied for the apps that
   commonly sideload (browsers, messengers, file managers present on the phone), reversible.
7. Restore point and Undo everything cover every change above except Remove.
8. **This phone (self-mode)**, moved into phase 1 at Ajim's request: the app pairs with the
   phone it runs on over Wireless debugging on the same phone (the pairing and connect services
   found by mDNS on the phone's own address or localhost); the 6-digit code is typed into a
   notification reply field, so the person stays in Settings. Needs Wi-Fi on (Android's rule)
   and Android 11+. Everything in 2 to 7 works on it the same way, with two extra refusals: never
   Bloatless itself, and never switch off Wireless debugging or Developer options from inside.
9. The UI of the approved mockup (`docs/superpowers/specs/assets/2026-11-27-phone-tab-screens.html`, four
   screens: Home "What do you want to clean?", Connect with the 6-digit code, Manage phone,
   Who showed that ad?). English UI text, "Bloatless by Ajim".

## Later phases (not built now, but phase 1 must not block them)

- **Phase 3, brand extras**: tested package lists per brand and OS version (Xiaomi/HyperOS first,
  then Samsung One UI, Oppo/Realme ColorOS, Vivo, Honor), in the existing profile format.

## Non-goals

- Root, ROMs, permanently deleting system apps, changing the phone's launcher.
- Family Link style parental control, app time limits, Play Store blocking.
- Phones and tablets below Android 11 as targets (they need USB and a computer once).
- iPhone/iPad.

## Anti-goals (a failure even if it "works")

- Anything that breaks calls, SMS, OTP or banking notifications, the keyboard, or the phone's
  own settings. Phase 1 acts only on **user-installed apps** (not system, not the phone's own
  vendor apps) plus Block ads and the install-permission switch; the static denylist still
  applies, and Bloatless never touches its own package or the person's chosen keyboard,
  default SMS, dialer or launcher.
- Removing an app without the person seeing that it cannot be put back.
- A TV feature getting worse: TV Setup and Manage behave exactly as in 1.0.9 (Ajim: "don't touch
  the TV, its setup is good now"). The TV flows' code is not edited beyond listing phones on Home
  and the Home chooser's "A TV" row leading to today's TV Setup; every existing TV test and
  screenshot must pass unchanged, except Home's own screenshots.

## Constraints

- One app (approach A): the TV and phone flows share the engine, planner, journal, ledger,
  restore point, gate (screen lock prompt), signed index and reports.
- Every write to the target goes planner → renderer allowlist → journaled engine, with priors.
- The controlling phone runs Android 9+ today (MIN_SDK 28). Pairing needs TLS 1.3 with the
  keying-material export; on Android 10+ that is the public `android.net.ssl.SSLSockets`
  API. Phone/tablet mode may require Android 10+ on the controlling phone; TV mode keeps 9+.
- `adb/pairing` is an empty module and `adb/wire` refuses TLS today (`NotSupportedTlsUpgrader`).
  Discovery (NsdDiscovery) already listens for `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp`.
- The data model calls every device a `Tv` (`Tv`, `TvId`, `DeviceFacts`). Phase 1 keeps those
  types and adds a kind; a rename is not part of this work.
- Secrets (the ADB key, paired certificates) stay in the phone's existing key store; nothing
  new goes off the phone.

## Approaches

- **A. Phone mode in the same Bloatless app (picked).** Most reuse; one app for people; pairing
  built once serves phase 1 and phase 2. Cost: the app grows, Home gains a chooser.
- **B. A separate "Bloatless Phone" app on shared modules.** Simpler UI per app, but two apps to
  sign, release and keep in step, and two installs for people.
- **C. Self-mode through the Shizuku app.** No pairing code of our own for self-mode, but parents
  must install and understand Shizuku, and it does nothing for cleaning another phone.

Ajim picked A, phased as above.

## Decided

**Connecting (pairing and TLS)**
- Implement ADB Wireless debugging in `adb/pairing` and `adb/wire`: the pairing exchange
  (TLS 1.3 to the `_adb-tls-pairing` port, SPAKE2 over the 6-digit code bound to the TLS
  exported keying material, then the peer-info exchange carrying our ADB public key), and the
  connect path (`_adb-tls-connect` port, STLS upgrade with our phone-mode key's certificate). Build
  note (emulator, Android 15): adbd's connect certificate differs from its pairing one and changes after
  another pairing, so it is not pinned (as adb's own client); the identity read after the handshake
  tells phones apart (WrongTv). `TrustRecord.pairedAt` records the pairing.
- Endpoint for these devices: `Endpoint.Tls(host, port, serviceName)` (already in the model).
  The connect port changes on every Wireless debugging toggle; it is found again by mDNS
  service name, then by the last host with a manual port prompt.
- TV connections keep the plain 5555 path untouched.

**Model**
- `enum class DeviceKind { TV, PHONE, TABLET }` on the device record (default TV for every stored
  record and old JSON). Kind is read at connect: `ro.build.characteristics` contains `tv` or
  the leanback feature → TV; contains `tablet` → TABLET; else PHONE.

**Reads (new probe kinds, read-only)**
- User apps with installer and first-install time (`pm list packages -3 -i -U` plus the package
  dump's `firstInstallTime`), launcher-visible or not, appops SYSTEM_ALERT_WINDOW and
  REQUEST_INSTALL_PACKAGES modes, notification counts per app in the last day where the firmware
  reports them.
- "Who showed that ad?": the last foreground and overlay events (usage events
  MOVE_TO_FOREGROUND / ACTIVITY_RESUMED from `dumpsys usagestats` or `cmd usagestats`, and
  `dumpsys window` application-overlay windows), newest first, last 30 minutes.

**Writes (new ops or op uses, each with prior and inverse)**
- Switch off: `Op.Disable` on a user app (exists). Remove: `Op.Uninstall` on a user app, no
  inverse, behind an explicit confirm naming the app.
- AppOps set to ignore/deny and back: generalise `Op.AppOpAllow` into an app-op set op with the
  prior mode, `AppOpName` gaining POST_NOTIFICATION and REQUEST_INSTALL_PACKAGES.
- Block ads: the 1.0.9 `PlanRequest.BlockAds` as is.

**Planner rules for phones**
- Refuse any write on a system app, on Bloatless itself, on the current default keyboard, SMS,
  dialer, launcher and assistant, and on packages in the static denylist.
- "Suspicious" is a read-side score only; nothing is changed without a tap.

**UI** (per the approved mockup)
- Home: "What do you want to clean?" with A TV / This phone /
  Another phone or tablet (all three live in phase 1), and "Your devices" listing TVs and phones together with a Check tag
  when suspicious apps exist.
- Connect: the four steps and the 6-digit field; a Xiaomi note for "USB debugging (Security
  settings)" when the target's brand is Xiaomi/Redmi/POCO and a write is refused.
- Manage phone: stats (suspicious, switched off, restore point), Who showed that ad?, Suspicious
  apps, Block ads, Apps from outside Play Store, Restore point. Brand extras appear in phase 3.
- Who showed that ad?: the newest app with its facts and Remove / Stop drawing over apps / Mute,
  then "Also in front recently".

**Release**: phase 1 ships as Bloatless 1.1.0.

## Calls made after the builder check (Claude's, for Ajim to check)

1. **Keys.** The TV ADB key stays exactly as it is (PURPOSE_SIGN, PKCS#1 v1.5 only, no general
   signing oracle), so no paired TV asks "Allow?" again. Phone mode gets a **second key** in the
   Android Keystore, non-exportable, allowing SHA256withRSA and RSA-PSS signing, used for the
   self-signed X.509 client certificate, the pairing peer-info and the TLS 1.3 CertificateVerify.
   "Reset my key" resets both; the security notes are updated to say there are two keys and why.
2. **User app vs the phone's own apps.** Actionable in phase 1: packages without FLAG_SYSTEM and
   not an updated system app, with a code path under `/data/app`. Among those, a **preload**
   (installer unknown and first install within one day of the phone's first boot) may be
   switched off (reversible) but never removed, and shows "came with the phone". Everything with
   FLAG_SYSTEM (GetApps, msa on Xiaomi) waits for phase 3's tested brand lists.
3. **Frozen interfaces.** Bloatless is Ajim's fork; his approval of this document is the sign-off.
   The plan's first task adds the one-paragraph RFC the frozen files ask for
   (`docs/rfc/RFC-PHONE-1.md`) naming every change to `Model.kt` and `Ops.kt`.
4. **Renderer guards stay as they are for TVs.** `Op.AppOpAllow` (launcher only) and `Op.Uninstall`
   (our own apps, every user) are unchanged. Phones get **new ops**: `Op.SetAppOp(pkg, op, mode)`
   with the prior mode (inverse: the prior), and `Op.RemoveUserApp(pkg)` rendered
   `pm uninstall --user 0 <pkg>` (no inverse). The renderer stays device-kind-blind; the planner
   enforces the phone rules (user apps only, never Bloatless, keyboard, SMS, dialer, launcher,
   assistant, denylist).
5. **No Setup for phones.** On first connect Bloatless reads a baseline snapshot and writes
   nothing; that baseline plus the ledger is the restore point, kept on the controlling phone
   (nothing is written to the target's storage in phase 1). No profile is needed
   (`profileId = null`). A new `PhoneManageMachine` drives the Manage phone screen; the TV
   `ManageMachine` is not changed except to list phones on Home.
6. **Controlling phone: Android 10+ for phone mode** (public `android.net.ssl.SSLSockets` keying
   material export, TLS in `android/platform`); on Android 9 the "Another phone or tablet" row says
   it needs Android 10. TV mode stays Android 9+.
7. The mockup is now in the repo (`docs/superpowers/specs/assets/2026-11-27-phone-tab-screens.html`).

## Left to the builder

- The SPAKE2 implementation (a port compatible with BoringSSL's ADB pairing, from an
  Apache-2.0 source such as spake2-java / libadb-android, with its licence kept) or another
  correct one.
- Exact shell lines for the reads, per Android version, and their parsers, with fixtures from
  real phones (Xiaomi, Samsung, Oppo) as tests.
- Which installer packages count as "outside Play Store", and which apps get the
  install-permission switch (from what is installed on the target).
- Screen details beyond the mockup, strings, and screenshots.
- How the pairing is tested: JVM tests against published vectors and a loopback fake device, plus
  an emulator (Android 11+) paired from the app or from a JVM harness through `adb forward`.
