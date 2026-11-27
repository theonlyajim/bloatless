# Bloatless for phones and tablets (phase 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bloatless 1.1.0 cleans a phone or tablet (another one over Wi-Fi, or the phone it runs on) of adware: Who showed that ad?, Suspicious apps with Switch off / Remove / Stop drawing over apps / Mute, Block ads, and blocking APK installs from outside the Play Store, all journaled and put back by Undo, without changing any TV flow.

**Architecture:** ADB Wireless debugging (pairing with the 6-digit code, then the TLS connect) is built in `adb/pairing` and a real `TlsUpgrader`; phones live in their own repository (`PhoneRepository`, documents under `phones/`) so no TV machine ever sees one; new phone-only ops, reads, planner request and two machines (`PhoneConnectMachine`, `PhoneManageMachine`) reuse the engine, journal, ledger, gate and Block ads. A new start screen "What do you want to clean?" leads to today's TV Setup and TV Manage unchanged, or to the phone screens.

**Tech Stack:** Kotlin, Jetpack Compose, BouncyCastle (already in the build), Android Keystore, `android.net.ssl.SSLSockets` (API 29+), Roborazzi, Gradle (`JAVA_HOME=~/.local/bloatless-toolchain/jdk ./gradlew`).

**Spec:** `docs/superpowers/specs/2026-11-27-phones-and-tablets-design.md` (and its mockup `docs/superpowers/specs/assets/2026-11-27-phone-tab-screens.html`)

## Global Constraints

- TV flows unchanged: no edit to `SetupMachine`, `ManageMachine`, `HomeScreenMachine`, TV planner requests or TV renderer guards; every existing TV test and screenshot passes unchanged (only the new start screen's shots are new).
- Targets: Android 11+ (SDK 30) phones and tablets. Controlling phone in phone mode: Android 10+ (SDK 29); TV mode stays Android 9+.
- Phase 1 acts only on user apps: no FLAG_SYSTEM, not an updated system app, code path under `/data/app`. A preload (installer unknown and first install within 1 day of first boot) may be switched off, never removed, and shows "came with the phone".
- Never act on: Bloatless itself, the default keyboard, SMS, dialer, launcher, assistant, packages in the static denylist; in self-mode also never Wireless debugging / Developer options.
- Remove = `pm uninstall --user 0 <pkg>`, no inverse, behind a confirm that names the app and says it cannot be put back.
- The TV ADB key is not changed; phone mode uses a second, non-exportable Keystore key (SHA256withRSA and RSA-PSS) for its X.509 client certificate. "Reset my key" resets both.
- Every write: planner → renderer allowlist → journaled engine, with priors. `ShellRenderer` contains no `$(`.
- Frozen files (`Model.kt`, `Ops.kt`) change only as listed in `docs/rfc/RFC-PHONE-1.md` (Task 1).
- English UI text; "Bloatless by Ajim"; screens per the mockup.
- Release name: Bloatless 1.1.0 (versionCode 110).

## Review Focus

- The 6-digit code typed wrong, or the pairing port gone (Wireless debugging switched off mid-pair): a plain "That code didn't work. Check the code on the phone and try again", no crash, no half-saved device. → Task 3 test `aWrongCodeFailsCleanly`, Task 8 test `aWrongCodeLeavesNoDevice`.
- The connect port changes after the target's Wireless debugging is toggled or it restarts: Bloatless finds it again by mDNS service name without pairing again. → Task 5 test `aNewPortIsFoundByServiceName`.
- Self-mode switching off its own connection: Bloatless never offers Developer options / Wireless debugging / itself as an action. → Task 7 test `selfModeNeverTargetsItsOwnConnection`.
- A user app that is the person's default keyboard or SMS app showing up as "suspicious": listed only with a "used by the phone" note and no actions. → Task 7 test `rolesAreNeverActedOn`, Task 6 test `rolesAreReadPerAndroidVersion`.
- A TV regression: the start screen leads into today's TV Setup and Manage and nothing else in TV flows changed. → Task 9 test `aTvRowOpensTodaysManage` and the full TV screenshot suite unchanged.

---

### Task 1: RFC, model and phone ops

**Files:**
- Create: `docs/rfc/RFC-PHONE-1.md`
- Modify: `core/model/.../Model.kt` (`DeviceKind`, `Tv.kind`), `core/model/.../Ops.kt` (`Op.SetAppOp`, `Op.RemoveUserApp`, `AppOpName`, `AppOpMode`)
- Modify: `core/ops/.../ShellRenderer.kt`, `core/ops/.../UndoOrder.kt`, `core/engine/.../OpJson.kt`, `core/backup/.../ChangeJson.kt`, `core/backup/.../RestoreCommands.kt`, `core/flows/.../LogCodes.kt`, `core/flows/.../DocumentTvRepository.kt` (`kind` field, default TV)
- Test: `core/ops/src/test/.../PhoneOpsTest.kt`, golden cases `73-set-app-op-ignore`, `74-set-app-op-back`, `75-remove-user-app`

**Interfaces:**
- Produces: `enum class DeviceKind { TV, PHONE, TABLET }`; `Tv.kind: DeviceKind = DeviceKind.TV`; `enum class AppOpName { SYSTEM_ALERT_WINDOW, POST_NOTIFICATION, REQUEST_INSTALL_PACKAGES }`; `enum class AppOpMode { ALLOW, IGNORE, DENY, DEFAULT }`; `data class Op.SetAppOp(val pkg: PackageName, val appOp: AppOpName, val mode: AppOpMode) : Op` (prior: `Prior.settingValue` = prior mode name); `data class Op.RemoveUserApp(val pkg: PackageName) : Op`.

- [ ] **Step 1:** Write `RFC-PHONE-1.md`: one paragraph naming the four changes above and why (phones), signed off by the approved design.
- [ ] **Step 2: Failing tests** `PhoneOpsTest`: `setAppOpRendersAppopsSet` (`appops set --user 0 'pkg' SYSTEM_ALERT_WINDOW ignore`, privilege `PROFILE_STEP`, verify reads `appops get --user 0 'pkg' <OP>`); `setAppOpInverseIsThePriorMode` (prior "allow" → `SetAppOp(..., ALLOW)`); `removeUserAppIsUser0AndHasNoInverse` (`pm uninstall --user 0 'pkg'`, inverse null); `checkReadsTheMode` (output `SYSTEM_ALERT_WINDOW: ignore` passes for IGNORE, `allow` fails); `theTvAppOpAllowIsUnchanged` (golden for `Op.AppOpAllow` still renders as before); round trip of both ops through `OpJson` and `ChangeJson`; `Tv` JSON without `kind` decodes as `TV`.
- [ ] **Step 3:** `./gradlew -q :core:ops:test :core:engine:test :core:backup:test :core:flows:test` → FAIL (unresolved).
- [ ] **Step 4:** Implement; add the three golden files from reviewed output; `UndoOrder.target` maps `SetAppOp` to a new `Target.AppOp(pkg, appOp)` in the SETTINGS phase and `RemoveUserApp` to `Target.App`; `RestoreCommands` writes `appops set` lines and skips `RemoveUserApp` with a comment line.
- [ ] **Step 5:** `./gradlew -q test` → PASS (all TV goldens unchanged).
- [ ] **Step 6:** Commit `Phones: RFC-PHONE-1, DeviceKind and the phone ops`.

### Task 2: Phone-mode TLS identity

**Files:**
- Create: `adb/wire/src/main/kotlin/tv/cleanyour/adb/wire/TlsIdentity.kt` (interface), `adb/pairing/src/main/kotlin/tv/cleanyour/adb/pairing/AdbCertificate.kt`
- Create: `android/platform/src/main/kotlin/tv/cleanyour/android/platform/KeystoreTlsIdentity.kt`
- Modify: `adb/pairing/build.gradle.kts` (BouncyCastle), the app's "Reset my key" path (`AppGraph` / signer reset) to reset both keys
- Test: `adb/pairing/src/test/.../AdbCertificateTest.kt`

**Interfaces:**
- Produces: `interface TlsIdentity { val certificate: java.security.cert.X509Certificate; val privateKey: java.security.PrivateKey; val adbPublicKeyLine: String; suspend fun reset() }`; `object AdbCertificate { fun selfSigned(keyPair: java.security.KeyPair, signer: java.security.PrivateKey = keyPair.private): X509Certificate }` (CN=bloatless, SHA256withRSA, 10-year validity); `class KeystoreTlsIdentity(context): TlsIdentity` (alias `bloatless-phone-tls`, RSA-2048, purposes SIGN, digests SHA-256, paddings PKCS1 and PSS, non-exportable).

- [ ] **Step 1: Failing tests:** `aSelfSignedCertificateVerifiesWithItsOwnKey`; `thePublicKeyLineMatchesTheCertificateKey` (adbd's RSAPublicKey struct line from the cert key equals `AdbPublicKeyCodec.line`); `theTvSignerIsUntouched` (`KeystoreAdbSigner` key spec unchanged: a source-level test that its spec still lists only DIGEST_NONE and PKCS1).
- [ ] **Step 2:** `./gradlew -q :adb:pairing:test` → FAIL.
- [ ] **Step 3:** Implement (Keystore part has no JVM test; it is exercised in Task 11 on the emulator).
- [ ] **Step 4:** tests PASS. **Step 5:** Commit `Phones: a second key and certificate for Wireless debugging`.

### Task 3: Pairing with the 6-digit code

**Files:**
- Create in `adb/pairing/src/main/kotlin/tv/cleanyour/adb/pairing/`: `Spake2.kt` (BoringSSL-compatible SPAKE2 over Ed25519, roles client "adb pair client"/server "adb pair server"), `PairingAuth.kt` (SPAKE2 → HKDF-SHA256 "adb pairing_auth aes-128-gcm key" → AES-128-GCM with counter nonces), `PeerInfo.kt` (type 0 = RSA public key line, 8192-byte record), `PairingClient.kt` (header `version 1, type, 4-byte length`, the exchange order)
- Create: `adb/pairing/src/main/kotlin/tv/cleanyour/adb/pairing/TlsChannel.kt` (interface: `suspend fun exportKeyingMaterial(label: String, length: Int): ByteArray`, read/write, `peerCertificate`)
- Test: `adb/pairing/src/test/.../Spake2Test.kt`, `PairingClientTest.kt` (a fake device implementing the server side), and the licence notice if code is ported (keep the upstream Apache-2.0 header and add to `THIRD_PARTY_NOTICES`)

**Interfaces:**
- Consumes: Task 2 `TlsIdentity`.
- Produces: `sealed interface PairingResult { data class Paired(val deviceCertSha256: Sha256, val deviceName: String?) : PairingResult; data object WrongCode : PairingResult; data class Failed(val reason: String) : PairingResult }`; `class PairingClient(identity: TlsIdentity) { suspend fun pair(channel: TlsChannel, code: String): PairingResult }` with code shape `^[0-9]{6}$`; exporter label `"adb-label\u0000"`, 64 bytes.

- [ ] **Step 1: Failing tests:** `bothSidesAgreeOnTheKey` (client/server SPAKE2 with the same password derive the same key; different passwords differ); `matchesBoringSslVectors` (fixed scalar test vectors checked in under `src/test/resources/spake2/`, taken from BoringSSL's spake25519 test); `aPairingWithTheRightCodeReturnsTheDeviceCert`; `aWrongCodeFailsCleanly` (→ `WrongCode`, channel closed, nothing thrown); `aCodeOfTheWrongShapeIsRefusedBeforeConnecting`; `peerInfoCarriesOurAdbKeyLine`.
- [ ] **Step 2:** `./gradlew -q :adb:pairing:test` → FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** PASS. **Step 5:** Commit `Phones: Wireless debugging pairing (SPAKE2)`.

### Task 4: The TLS connect

**Files:**
- Create: `android/platform/src/main/kotlin/tv/cleanyour/android/platform/AndroidTlsUpgrader.kt` (`TlsUpgrader` over SSLSocket, TLS 1.3, client cert from `TlsIdentity`, server cert pinned to the paired SHA-256), `android/platform/.../AndroidTlsChannel.kt` (`TlsChannel` using `SSLSockets.exportKeyingMaterial`, `@RequiresApi(29)`)
- Modify: `adb/wire/.../Connection.kt` (STLS branch passes the device pin through instead of `null`), `adb/session/.../AdbSessionManager.kt` (a second instance for phones built with the upgrader; the TV instance keeps `tls = null`)
- Test: `adb/wire/src/test/.../StlsTest.kt` (fake upgrader: STLS answered, pin passed; TV path with `tls = null` unchanged)

**Interfaces:**
- Consumes: Task 2 `TlsIdentity`, `TrustRecord.tlsCertSha256`.
- Produces: `AndroidTlsUpgrader(identity: TlsIdentity, pinOf: (Endpoint) -> Sha256?)`; `AppGraph.phoneSessions: SessionManager`.

- [ ] **Step 1: Failing tests:** `stlsUpgradesWithTheDevicesPin`; `aTvWithoutTlsStillRefusesStls` (the existing message, `tls = null`).
- [ ] **Step 2–4:** FAIL → implement → `./gradlew -q :adb:wire:test :adb:session:test` PASS.
- [ ] **Step 5:** Commit `Phones: the TLS connect with a pinned device certificate`.

### Task 5: Phone records, discovery and access

**Files:**
- Create in `core/flows`: `PhoneRepository.kt` (`TvRepository` implementation over `DocumentStore` under `phones/`, records with `kind != TV`), `PhoneAccess.kt` (connect a phone: mDNS `_adb-tls-connect` by service name, then last host with the remembered port, then ask for the port)
- Modify: `core/probe/.../AdbProber.kt` facts read (`ro.build.characteristics`, leanback feature) → `DeviceKind`, `app/.../AppGraph.kt` (wire `PhoneRepository`, `PhoneAccess`, `phoneSessions`)
- Test: `core/flows/src/test/.../PhoneAccessTest.kt`, `core/probe/src/test/.../DeviceKindTest.kt`

**Interfaces:**
- Produces: `class PhoneRepository(documents: DocumentStore) : TvRepository`; `class PhoneAccess(sessions: SessionManager, discovery: Discovery, phones: PhoneRepository, clock: Clock) { suspend fun session(id: TvId): AccessResult; suspend fun pairAndSave(pairing: ServiceRef, connect: ServiceRef?, code: String, self: Boolean): PairOutcome }`; `fun DeviceKind.Companion.of(characteristics: String, leanback: Boolean): DeviceKind`.

- [ ] **Step 1: Failing tests:** `kindFromCharacteristics` (`tv`→TV, `tablet,nosdcard`→TABLET, `default`→PHONE, leanback→TV); `aNewPortIsFoundByServiceName` (record port 37000, discovery now shows the same service name at 41000 → connects to 41000, record updated); `phonesNeverAppearInTheTvRepository`; `pairAndSaveStoresTrustWithTheDeviceCert`.
- [ ] **Step 2–4:** FAIL → implement → PASS (`:core:flows:test :core:probe:test`).
- [ ] **Step 5:** Commit `Phones: phone records, finding them again, connecting`.

### Task 6: Phone reads

**Files:**
- Create in `core/probe`: `PhoneProbe.kt` (interface + `AdbPhoneProbe`), `PhoneParsers.kt`, fixtures under `core/probe/src/test/resources/phone/` (Xiaomi HyperOS, Samsung One UI, Oppo ColorOS; `pm list packages -3 -i -U`, package dumps, `appops get`, `cmd role get-role-holders`, `dumpsys usagestats`, `dumpsys window`)
- Test: `core/probe/src/test/.../PhoneParsersTest.kt`

**Interfaces:**
- Produces: `data class PhoneApp(val pkg: PackageName, val label: String?, val installer: String?, val firstInstallMs: Long?, val launcherVisible: Boolean, val drawsOver: Boolean, val canInstallApps: Boolean, val preload: Boolean, val enabled: Boolean, val notificationsMuted: Boolean)`; `data class PhoneRoles(val keyboard: PackageName?, val sms: PackageName?, val dialer: PackageName?, val launcher: PackageName?, val assistant: PackageName?)`; `data class InFront(val pkg: PackageName, val atMs: Long, val over: PackageName?, val overlay: Boolean)`; `interface PhoneProbe { suspend fun apps(s: TvSession): List<PhoneApp>; suspend fun roles(s: TvSession): PhoneRoles; suspend fun recentlyInFront(s: TvSession, sinceMs: Long): List<InFront>; suspend fun firstBootMs(s: TvSession): Long? }`.

- [ ] **Step 1: Failing tests** on each fixture: `userAppsExcludeSystemAndUpdatedSystem`; `aPreloadIsKnownByInstallerAndFirstBoot`; `hiddenIconsAreFound`; `drawsOverReadsAppops`; `rolesAreReadPerAndroidVersion` (role holders on 11+, the secure settings fallback); `recentlyInFrontIsNewestFirstWithWhatItCoveredAndOverlays`.
- [ ] **Step 2–4:** FAIL → implement → `./gradlew -q :core:probe:test` PASS.
- [ ] **Step 5:** Commit `Phones: reading apps, roles and what was in front`.

### Task 7: Phone plans and the safety rules

**Files:**
- Modify: `core/planner/.../Planner.kt` (`PlanKind.PHONE_ACTION`, `PlanRequest.PhoneAction`), create `core/planner/.../PhoneRules.kt`, modify `DefaultPlanner.kt` (`Draft.phoneAction`)
- Test: `core/planner/src/test/.../PhoneActionPlanTest.kt`

**Interfaces:**
- Consumes: Task 1 ops, Task 6 `PhoneApp`, `PhoneRoles`.
- Produces: `enum class PhoneVerb { SWITCH_OFF, SWITCH_ON, REMOVE, STOP_DRAWING, ALLOW_DRAWING, MUTE, UNMUTE, BLOCK_SIDELOAD, ALLOW_SIDELOAD }`; `data class PlanRequest.PhoneAction(val verb: PhoneVerb, val pkgs: List<PackageName>, val apps: List<PhoneApp>, val roles: PhoneRoles, val self: Boolean, val ownPkg: PackageName) : PlanRequest`; `object PhoneRules { fun refusal(app: PhoneApp?, verb: PhoneVerb, roles: PhoneRoles, self: Boolean, ownPkg: PackageName): String? }`.

- [ ] **Step 1: Failing tests:** `switchOffIsADisableWithPrior`; `removeIsUser0AndRefusedForAPreload`; `stopDrawingSetsSystemAlertWindowIgnoreWithThePriorMode`; `muteSetsPostNotificationIgnore`; `blockSideloadDeniesRequestInstallPackagesForEveryAppThatHasIt`; `rolesAreNeverActedOn` (keyboard, SMS, dialer, launcher, assistant refused with "used by the phone"); `systemAppsAreRefused`; `selfModeNeverTargetsItsOwnConnection` (own package, `com.android.settings`, developer options refused when `self`); `undoEverythingPutsAppOpsBack` (UndoEverything over these records restores modes and enables; Remove is listed as not put back); `nothingIsPlannedForAPhoneWhenTheAppAlreadyHasThatState`.
- [ ] **Step 2–4:** FAIL → implement → `./gradlew -q :core:planner:test` PASS (all TV planner tests unchanged).
- [ ] **Step 5:** Commit `Phones: plans for the app actions, with the safety rules`.

### Task 8: Connect and Manage machines

**Files:**
- Create in `core/flows`: `PhoneConnectMachine.kt` (another phone: choose the device seen by mDNS or type its address, then the code; self: the phone's own pairing service, the code from the notification reply), `PhoneManageMachine.kt` (baseline snapshot on first connect, stats, suspicious list, Who showed that ad?, actions through `PlanRunner`, Block ads through `BlockAds`, Undo everything, debugging off when leaving)
- Create: `core/flows/.../Suspicion.kt` (reasons: draws over apps, hidden icon, installed in the last 14 days, from outside the Play Store; roles shown with "used by the phone" and no actions)
- Test: `core/flows/src/test/.../PhoneConnectMachineTest.kt`, `PhoneManageMachineTest.kt`, `SuspicionTest.kt`

**Interfaces:**
- Consumes: Tasks 5–7, `BlockAds`, `PlanRunner`, `GateKeeper`, `RunLedger`.
- Produces: `PhoneConnectState` (`Choosing`, `NeedsCode(device: String, self: Boolean)`, `Pairing`, `Failed(message: PairFail)`, `Done(id: TvId)`), `PhoneConnectIntent` (`Pick`, `TypeAddress`, `Code(code)`, `Retry`); `PhoneManageState(phone, apps, suspicious: List<Suspect>, lastInFront: List<InFront>, blockAds: BlockAdsTile, sideloadBlocked: Boolean, restorePointAtMs: Long?, busy: Boolean)`; `PhoneManageIntent` (`Act(verb, pkg)`, `ConfirmRemove(pkg)`, `RefreshWho`, `SetBlockAds(on)`, `SetSideload(blocked)`, `UndoEverything`, `Leave`); `data class Suspect(val app: PhoneApp, val reasons: Set<Reason>, val usedByPhone: Boolean)`; `enum class Reason { DRAWS_OVER, HIDDEN_ICON, NEW, OUTSIDE_PLAY }`.

- [ ] **Step 1: Failing tests:** `aWrongCodeLeavesNoDevice`; `pairingSavesThePhoneWithItsKind`; `selfModeUsesTheOwnPairingService`; `firstConnectTakesABaselineAndWritesNothing`; `suspiciousIsScoredAndRolesHaveNoActions`; `removeAsksFirstAndNamesTheApp`; `whoShowedThatAdIsTheNewestNonSystemAppInFront` (skips the launcher, Bloatless and WhatsApp-like apps the person was using only when an overlay app came after them); `blockAdsWorksOnAPhone` (reuses `BlockAds`); `leavingTurnsDebuggingOff`; `aXiaomiRefusalShowsTheSecuritySettingsNote` (a write refused with the HyperOS "USB debugging (Security settings)" SecurityException on a Xiaomi/Redmi/POCO phone sets `securitySettingsNeeded = true`, shown under the step list).
- [ ] **Step 2–4:** FAIL → implement → `./gradlew -q :core:flows:test` PASS.
- [ ] **Step 5:** Commit `Phones: connect and manage`.

### Task 9: Screens and navigation

**Files:**
- Create: `feature/phone/` module (`StartScreen.kt` "What do you want to clean?" + Your devices, `PhoneConnectScreen.kt`, `PhoneManageScreen.kt`, `WhoShowedScreen.kt`, `SuspiciousScreen.kt`, strings), `app/.../PairingCodeNotification.kt` (RemoteInput reply field for self-mode)
- Modify: `app/.../AppRoot.kt` (`Dest.Start`, `Dest.PhoneConnect(self: Boolean)`, `Dest.Phone(id)`, `Dest.Who(id)`, `Dest.Suspicious(id)`; start at `Dest.Start` unless a TV run is open or a TV setup is unfinished, which keep their current start), `settings.gradle.kts`, `app/build.gradle.kts`
- Test: `feature/phone/src/test/.../PhoneScreenshotTest.kt` (shots of the four mockup screens plus Suspicious, light/dark/font200/rtl), `app/src/test/.../AppRouteTest.kt` additions

**Interfaces:**
- Consumes: Task 8 states and intents.
- Produces: route strings `start`, `phone/connect/self`, `phone/connect/other`, `phone/<id>`, `who/<id>`, `suspicious/<id>`.

- [ ] **Step 1: Failing tests:** `aTvRowOpensTodaysManage` (start → TV row → `Dest.Manage(id)`); `theATvRowOpensTodaysSetup` (→ `Dest.Setup()`); `anOpenTvRunStillStartsInSetup` (`StartDestination.ResumeRun` unchanged); `phoneRoutes`; `anotherPhoneNeedsAndroid10Here` (on SDK 28 the row says "Needs Android 10 on this phone").
- [ ] **Step 2:** FAIL. **Step 3:** Implement the screens to the mockup.
- [ ] **Step 4:** `./gradlew -q :feature:phone:recordRoborazziDebug`, look at each PNG; `./gradlew -q test` → PASS with every TV screenshot unchanged (`git status` shows no changed PNG under `feature/setup`, `feature/manage`, `feature/launcher`).
- [ ] **Step 5:** Commit `Phones: the start screen and the phone screens`.

### Task 10: Emulator check, end to end

**Files:** none new (results go in the commit message and the final report).

- [ ] **Step 1:** Boot `bloatless_phone` (Android 11+ image; create one at API 34 if the current image is older), install the debug build, connect it to Wi-Fi.
- [ ] **Step 2:** Self-mode: start → This phone → enable Wireless debugging → pairing code via the notification → Paired; Manage phone lists apps; install a test overlay app (`adb install` of a tiny APK that requests SYSTEM_ALERT_WINDOW and draws a window), confirm Who showed that ad? names it, Stop drawing over apps works, Undo everything puts it back.
- [ ] **Step 3:** Another phone: a second emulator as target; pair from the first; Switch off and Block ads on the target; verify with `adb shell appops get` / `settings get global private_dns_mode`.
- [ ] **Step 4:** Record what passed and anything that did not in the commit message `Phones: emulator check`; fix failures through systematic debugging before Task 11.

### Task 11: Release 1.1.0

**Files:** `app/build.gradle.kts` (versionCode 110, versionName "1.1.0", archivesName `bloatless-1.1.0`)

- [ ] **Step 1:** `./gradlew -q test` → all PASS.
- [ ] **Step 2:** `./gradlew -q :app:assembleFullRelease`; `apksigner verify --print-certs` shows signer `2358ee3e…`.
- [ ] **Step 3:** Copy to `~/Desktop/ajim/bloatless-1.1.0.apk`; commit `Bloatless 1.1.0: phones and tablets`; push and `gh release create v1.1.0` only after Ajim says so.
