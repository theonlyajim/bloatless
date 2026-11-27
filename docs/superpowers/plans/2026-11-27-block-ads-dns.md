# Block ads (Private DNS) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** One "Block ads" switch (Setup → Customise and Manage) that sets the TV's Private DNS to AdGuard DNS, checks the TV still resolves names, and puts the TV's own settings back on failure, off, and Undo everything.

**Architecture:** Two new allowlisted `SettingKey`s and one read-only `Op.CheckDns` in the renderer; a `PlanRequest.BlockAds(on, changes)` planned like the other small plans; a `BlockAds` helper in core/flows that runs the plan, and on a failed check abandons the run and plans `BlockAds(on = false)` from the ledger. Setup runs it after the clean-up (before Apps to add); Manage gets a dashboard tile.

**Tech Stack:** Kotlin, Jetpack Compose, Gradle (`JAVA_HOME=~/.local/bloatless-toolchain/jdk ./gradlew`), Roborazzi screenshots.

**Spec:** `docs/superpowers/specs/2026-11-27-block-ads-dns-design.md`

## Global Constraints

- Provider hostname: `dns.adguard-dns.com` (one constant: `BlockAds.HOST`).
- Android 9 (SDK 28) and later only; not offered, and the planner refuses, below 28.
- Off by default (`WizardDraft.blockAds = false`).
- Customise copy, exact: title "Block ads", line "Blocks ads and trackers in apps for the whole TV (AdGuard DNS). YouTube ads stay: use SmartTube for those."
- Failure copy, exact: "Block ads was turned off: the TV could not reach AdGuard DNS".
- UI text English; every TV write goes through planner → renderer allowlist → journal.
- `ShellRenderer` may not contain `$(`: raw shell lines live in their own object (as `EveryUserLines`).
- Replanning an applied TV returns an empty plan.

## Review Focus

- A TV where `private_dns_mode` was already `hostname` with another provider before Bloatless: off/undo must restore that provider, not delete it. → Task 2 test `offRestoresAnotherProviderTheTvHad`.
- A network where ping (ICMP) is blocked but DNS works: the check must pass (it reads the resolved `PING host (ip)` line, not the ping result). → Task 1 test `aResolvedNameWithNoReplyPasses`.
- The check failing mid-Setup must not undo the clean-up or the home screen, only the two DNS settings. → Task 3 test `aFailedCheckPutsBackOnlyTheDnsSettings`.
- Turning it off on a TV where Bloatless never set it (the person set AdGuard themselves): off changes nothing. → Task 2 test `offWithoutOurRecordsIsEmpty`.
- The switch on an Android 8 TV: not shown in Customise, and the tile says it needs Android 9. → Task 4 test `notOfferedBelowAndroid9`, Task 5 test `tileSaysAndroid9`.

---

### Task 1: Setting keys and the DNS check op

**Files:**
- Modify: `core/model/src/main/kotlin/tv/cleanyour/core/model/Model.kt` (enum `SettingKey`)
- Modify: `core/model/src/main/kotlin/tv/cleanyour/core/model/Ops.kt` (add `Op.CheckDns`)
- Create: `core/ops/src/main/kotlin/tv/cleanyour/core/ops/DnsCheckLines.kt`
- Modify: `core/ops/src/main/kotlin/tv/cleanyour/core/ops/ShellRenderer.kt` (render, inverse = null, check)
- Modify: `core/engine/src/main/kotlin/tv/cleanyour/core/engine/OpJson.kt` (encode/decode `check_dns`)
- Test: `core/ops/src/test/kotlin/tv/cleanyour/core/ops/DnsCheckTest.kt`, plus OpJson round trip test file already covering every op

**Interfaces:**
- Produces: `SettingKey.PRIVATE_DNS_MODE(GLOBAL, "private_dns_mode", ^(off|opportunistic|hostname)$)`, `SettingKey.PRIVATE_DNS_SPECIFIER(GLOBAL, "private_dns_specifier", ^(?=.{1,253}$)[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*$)`; `data class Op.CheckDns(val host: String) : Op`; `object DnsCheckLines { const val PROBE_HOST = "connectivitycheck.gstatic.com"; fun check(host: String): String }`.

- [ ] **Step 1: Failing tests** in `DnsCheckTest`:
  - `rendersOneReadOnlyLine`: `render(Op.CheckDns(PROBE_HOST))` has privilege `READ`, one line equal to `DnsCheckLines.check(PROBE_HOST)`, no transfer, timeout ≥ 20 000 ms.
  - `aResolvedNameWithNoReplyPasses`: `check(op, "PING connectivitycheck.gstatic.com (142.250.4.94) 56(84) bytes of data.\n", null) == VerifyResult.Ok`.
  - `anUnknownHostFails`: `check(op, "ping: unknown host connectivitycheck.gstatic.com\n", null)` is `Mismatch`; also empty output is `Mismatch`.
  - `aHostOutsideTheShapeIsRefused`: rendering `Op.CheckDns("a;rm -rf /")` throws `RenderRefused`.
  - `settingShapes`: `PRIVATE_DNS_MODE.valueShape` matches `hostname`, `off`, rejects `strict`; `PRIVATE_DNS_SPECIFIER.valueShape` matches `dns.adguard-dns.com`, rejects `DNS.example.com`, `a b`, `-a.com`.
- [ ] **Step 2:** `./gradlew -q :core:ops:test` → FAIL (unresolved `CheckDns`).
- [ ] **Step 3:** Implement. `DnsCheckLines.check(host)` returns, for a host matching the specifier shape:
  `for i in 1 2 3 4 5; do ping -c 1 -W 3 '<host>' 2>&1 | grep -m 1 '^PING ' && break; sleep 2; done; true`
  Render it with `ShellLine(...)`, `Privilege.READ`, verify `null`, timeout 30 000 ms, `CAP_DEFAULT`. `check`: `Ok` when any trimmed line starts with `"PING "`, else `Mismatch("PING <host>", first line or "<nothing>")`. `inverse` → `null`. Add `check_dns` with `host` to OpJson.
- [ ] **Step 4:** `./gradlew -q :core:ops:test :core:engine:test :core:model:test` → PASS (update any exhaustive-`when` and op-list golden tests that now name the new op).
- [ ] **Step 5:** Commit `Block ads: Private DNS setting keys and the DNS check op`.

### Task 2: The BlockAds plan

**Files:**
- Modify: `core/planner/src/main/kotlin/tv/cleanyour/core/planner/Planner.kt` (`PlanKind.BLOCK_ADS`, `PlanRequest.BlockAds`)
- Modify: `core/planner/src/main/kotlin/tv/cleanyour/core/planner/DefaultPlanner.kt` (`Draft.blockAds`)
- Modify: `core/engine/.../PlanStore.kt` only if it stores `PlanKind` by an exhaustive list
- Test: `core/planner/src/test/kotlin/tv/cleanyour/core/planner/BlockAdsPlanTest.kt`

**Interfaces:**
- Consumes: Task 1 keys and `Op.CheckDns`.
- Produces: `data class PlanRequest.BlockAds(val on: Boolean, val changes: List<ChangeRecord>) : PlanRequest`; `PlanKind.BLOCK_ADS`; `DefaultPlanner.GROUP_BLOCK_ADS = "block_ads"`; `object BlockAdsSpec { const val HOST = "dns.adguard-dns.com"; fun isOn(settings: Map<SettingKey, String?>): Boolean }` in core/planner (mode == "hostname" && specifier == HOST).

- [ ] **Step 1: Failing tests** in `BlockAdsPlanTest` (snapshot with `facts.sdk = 30`, settings mode `null`, specifier `null` unless stated):
  - `onSetsTheHostThenTheModeThenChecks`: ops are exactly `[SettingsPut(SPECIFIER, HOST), SettingsPut(MODE, "hostname"), CheckDns(PROBE_HOST)]`, priors `settingValue = null` for both puts, the check's policy `STOP_AND_ROLLBACK`, the puts `STOP_AND_ROLLBACK`.
  - `onWhenAlreadyOnIsEmpty`: settings already HOST/hostname → zero steps.
  - `refusedBelowAndroid9`: `sdk = 27` → `PlanResult.Refused` with a reason containing "Android 9".
  - `offRestoresWhatTheLedgerSaysTheTvHad`: changes hold `SettingsPut(SPECIFIER, HOST)` prior `null` and `SettingsPut(MODE, "hostname")` prior `"opportunistic"`; snapshot is HOST/hostname → ops `[SettingsPut(MODE, "opportunistic"), SettingsPut(SPECIFIER, null)]` (mode first, so the TV never points at a deleted host).
  - `offRestoresAnotherProviderTheTvHad`: priors `"hostname"` and `"dns.nextdns.io"` → `SettingsPut(SPECIFIER, "dns.nextdns.io")` and no mode write (mode already equals `hostname`).
  - `offWithoutOurRecordsIsEmpty`: no changes, snapshot HOST/hostname → zero steps.
  - `undoEverythingPutsTheDnsBack`: an `UndoEverything` with the two records yields the same two restores (existing `Target.Setting` path; this test pins it).
- [ ] **Step 2:** `./gradlew -q :core:planner:test --tests '*BlockAdsPlanTest*'` → FAIL.
- [ ] **Step 3:** Implement `Draft.blockAds(on, changes)`: on → refuse below 28 ("Block ads needs Android 9 or later"), return if `BlockAdsSpec.isOn`, else the three steps in group `GROUP_BLOCK_ADS` with narrations "Pointing the TV at AdGuard DNS", "Switching on Private DNS", "Checking the TV still reaches the internet". Off → for MODE then SPECIFIER: the earliest change record of that key in `changes` (`UndoOrder` order); skip if none or if current equals its prior; else `SettingsPut(key, prior)` with `Prior(settingValue = current)`, narration "Putting back the TV's own DNS setting".
- [ ] **Step 4:** `./gradlew -q :core:planner:test` → PASS.
- [ ] **Step 5:** Commit `Block ads: the BlockAds plan`.

### Task 3: Running it, with the fallback

**Files:**
- Create: `core/flows/src/main/kotlin/tv/cleanyour/core/flows/BlockAds.kt`
- Test: `core/flows/src/test/kotlin/tv/cleanyour/core/flows/BlockAdsTest.kt` (uses the existing `Harness`)

**Interfaces:**
- Consumes: `PlanRunner.run`, `deps.runner.freshSnapshot`, `RunLedger.changes(tvId)`, `Engine.abandon`.
- Produces: `enum class BlockAdsResult { ON, OFF, UNCHANGED, NO_DNS, FAILED }`; `class BlockAds(runner: PlanRunner, engine: Engine, ledger: RunLedger, log: FlowLog) { suspend fun set(tv: Tv, session: TvSession, on: Boolean): BlockAdsResult }`.

- [ ] **Step 1: Failing tests:**
  - `onWithWorkingDnsIsOn`: fake TV answers the check line with a `PING ` line → `ON`, TV settings HOST/hostname, ledger holds both puts.
  - `aFailedCheckPutsBackOnlyTheDnsSettings`: check answers `ping: unknown host` → `NO_DNS`; TV settings back to their priors; no other setting or package changed by the fallback; log line `block ads: no dns, put back`.
  - `offAfterOnIsOff`, `onTwiceIsUnchanged` (empty plan → `UNCHANGED`).
- [ ] **Step 2:** run `./gradlew -q :core:flows:test --tests '*BlockAdsTest*'` → FAIL.
- [ ] **Step 3:** Implement `set`: plan `BlockAds(on, ledger.changes(tv.id))`; empty → `UNCHANGED`; run; `Finished` non-rolled-back → `ON`/`OFF`; `Paused` on an on-run → `engine.abandon`, then plan and run `BlockAds(false, ledger.changes(tv.id))` → `NO_DNS` (or `FAILED` if that run does not finish); anything else → `FAILED`. Log one line per outcome (`block ads: on|off|unchanged|no dns, put back|failed`).
- [ ] **Step 4:** tests PASS.
- [ ] **Step 5:** Commit `Block ads: run it and put the DNS back when the TV cannot reach it`.

### Task 4: Setup → Customise

**Files:**
- Modify: `core/model/.../Model.kt` (`WizardDraft.blockAds: Boolean = false`), `core/flows/.../DocumentTvRepository.kt` (persist `"block_ads"`), `core/flows/.../Flows.kt` (`SetupIntent.BlockAds(val on: Boolean)`), `core/flows/.../SetupMachine.kt` (deps `blockAds: BlockAds?`, extras `blockAdsOffered`, `doneBlockAds: BlockAdsResult?`; run after the main run and the look, before `installApps`), `app/.../AppGraph.kt` (wire `BlockAds`)
- Modify: `feature/setup/.../SetupScreens.kt` (SwitchRow in the Customise sheet after "Apps to add"; Done line), `feature/setup/src/main/res/values/strings.xml`
- Test: `core/flows/src/test/.../SetupBlockAdsTest.kt`, `SetupAppsTest.kt` draft round trip extended, `feature/setup` screenshot `customise_sheet_block_ads`

**Interfaces:**
- Consumes: Task 3 `BlockAds.set`, `BlockAdsResult`.
- Produces: strings `customise_block_ads` = "Block ads", `customise_block_ads_subtitle` = the exact Customise line, `done_block_ads_on` = "Ads are blocked (AdGuard DNS)", `done_block_ads_no_dns` = the exact failure copy.

- [ ] **Step 1: Failing tests:** `offByDefault` (new draft has `blockAds == false`, plan run contains no DNS ops); `onRunsAfterTheCleanUp` (ticked → after `run finished`, TV has HOST/hostname, Done extras `doneBlockAds == ON`); `notOfferedBelowAndroid9` (`sdk = 27` → `blockAdsOffered == false`, ticking ignored); draft round trip keeps `blockAds = true` and a pre-1.0.9 draft reads `false`.
- [ ] **Step 2:** run → FAIL.
- [ ] **Step 3:** Implement; the switch is shown only when `blockAdsOffered`.
- [ ] **Step 4:** `./gradlew -q :core:flows:test :feature:setup:testDebugUnitTest` and `recordRoborazziDebug` for the new shot → PASS; look at the PNG.
- [ ] **Step 5:** Commit `Block ads: the Customise switch in Setup`.

### Task 5: Manage tile

**Files:**
- Modify: `core/flows/.../ManageMachine.kt` (tile state `blockAds: BlockAdsTile` from the latest snapshot: `ON`, `OFF`, `NEEDS_ANDROID_9`, `BUSY`; intent `ManageIntent.SetBlockAds(on)` → `BlockAds.set`, gated like other writes), `feature/manage/.../ManageScreens.kt` (a `DashTileSpec` after Prayer times that toggles), strings
- Test: `core/flows/src/test/.../ManageBlockAdsTest.kt`, manage screenshot

**Interfaces:**
- Consumes: Task 2 `BlockAdsSpec.isOn`, Task 3 `BlockAds`.
- Produces: `enum class BlockAdsTile { ON, OFF, NEEDS_ANDROID_9, BUSY }`; strings `dash_block_ads` = "Block ads", `dash_block_ads_on` = "On: AdGuard DNS", `dash_block_ads_off` = "Off", `dash_block_ads_old` = "Needs Android 9", plus the failure copy.

- [ ] **Step 1: Failing tests:** `tileReadsTheTv` (snapshot HOST/hostname → `ON`); `tapTurnsItOnThenOff`; `tileSaysAndroid9` (`sdk = 27` → `NEEDS_ANDROID_9`, tap does nothing); `aFailedCheckShowsTheMessage`.
- [ ] **Step 2:** run → FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `./gradlew -q :core:flows:test :feature:manage:testDebugUnitTest` + screenshot → PASS.
- [ ] **Step 5:** Commit `Block ads: the Manage tile`.

### Task 6: Release 1.0.9

**Files:** `app/build.gradle.kts` (versionCode 109, versionName "1.0.9", archivesName `bloatless-1.0.9`)

- [ ] **Step 1:** `./gradlew -q test` → all PASS.
- [ ] **Step 2:** `./gradlew -q :app:assembleFullRelease`; `apksigner verify --print-certs` shows signer `2358ee3e…`.
- [ ] **Step 3:** Copy to `~/Desktop/ajim/bloatless-1.0.9.apk` (remove 1.0.8 copy); commit `Bloatless 1.0.9: Block ads`; push and `gh release create v1.0.9` only after Ajim says so.
