# Brand extras (phones, phase 3) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A phone's Manage screen offers "Clean brand extras": the brand, partner, Google, carrier and ad/tracking system apps from UAD-ng's list that are on the phone, switched off (and back on, one by one) with the phase 1 safety rules on top, and Bloatless relicensed GPL-3.0-or-later to ship that list.

**Architecture:** A Python converter turns UAD-ng's `uad_lists.json` into a bundled `phone-extras.tsv` in `:core:spec`, read by `BundledPhoneExtras`. A pure `BrandExtras` object in `:core:planner` decides what is listed, ticked, blocked and refused, from the catalogue, the phone's latest snapshot (`Snapshot.packages`, every package with its enabled state) and its roles; the planner's new `PlanRequest.BrandExtras` turns ticked packages into `Op.Disable` and "Turn back on" into `Op.Enable`, refusing through the same `BrandExtras` rules. `PhoneManageMachine` holds the view and the ticks; `:feature:phone` draws the card and the Brand extras page.

**Tech Stack:** Kotlin, Jetpack Compose, kotlinx.coroutines test, Python 3 (tools), Gradle with JDK 21 at `~/.local/bloatless-toolchain/jdk`.

**Spec:** `docs/superpowers/specs/2026-11-27-brand-extras-design.md`

## Global Constraints

- Licence: GPL-3.0-or-later for the whole repo (TV launcher and curtain included); upstream MIT notice kept; SPDX id `GPL-3.0-or-later`.
- Tiers: UAD `Recommended` ticked, `Advanced` unticked under "More · check first", `Expert` and `Unsafe` never in the bundled file.
- Only `Op.Disable` (switch off) and `Op.Enable` (turn back on); never uninstall a system package.
- Never listed, never planned: role holders (keyboard, SMS, dialer, launcher, assistant), `PhoneRules.CONNECTION`, `Denylist.staticReason(pkg) != null`, Bloatless's own package; nothing listed when `PhoneRoles.known == false`.
- `neededBy`: a package UAD says is needed by an app that is present, enabled and not in the same plan is unticked, moved to More, labelled "Needed by <name>", and refused by the planner; worked out again as ticks change; UAD `dependencies` unused.
- Only packages present in the snapshot are listed; Switch-off lists enabled ones, "Switched off" lists disabled ones.
- UI text English; "Bloatless by Ajim" branding stays.
- UAD-ng source pinned at commit `61fda8b` (main, 2026-11-27); the bundled file's header names it.
- Build: `export JAVA_HOME=~/.local/bloatless-toolchain/jdk` before `./gradlew`.

## Review Focus

- A phone whose brand UAD does not cover (or an emulator with only Google packages): the card shows only what is there (Google extras) or no card at all; never an empty Brand extras page with a live button. Test in Task 4 (`emptyViewHasNoGroups`) and Task 6 (`noExtrasNoCard`).
- A package that is both a role holder and UAD Recommended (e.g. Mi Browser set as default browser is not a role we read, but a vendor SMS app is): the role wins, it is never listed. Test in Task 4 (`roleHoldersAreNeverListed`).
- The person unticks the app that needs another, then the needed one becomes blocked again: ticks recompute both ways. Test in Task 4 (`neededByFollowsTheTicks`).
- A stale screen: the snapshot changed between view and tap (an app updated, re-enabled by OTA). The planner works from the fresh snapshot and skips packages already in the wanted state, so the run never fails on them. Test in Task 5 (`alreadyOffIsSkippedNotFailed`).
- A Xiaomi phone refusing `pm disable-user` without "USB debugging (Security settings)": the existing skipped-step path shows FAILED plus the Xiaomi note on the Brand extras page. Test in Task 6 (`xiaomiRefusalShowsTheNoteOnExtras`).

---

### Task 1: Relicense to GPL-3.0-or-later

**Files:**
- Modify: `LICENSE` (full GPL-3.0 text from https://www.gnu.org/licenses/gpl-3.0.txt, then a short "Bloatless by Ajim ... either version 3 of the License, or (at your option) any later version" header at the top)
- Modify: `THIRD-PARTY-NOTICES` (keep the upstream MIT notice verbatim under "Clean Your TV (MIT)", add "Universal Android Debloater Next Generation lists (GPL-3.0-or-later), commit 61fda8b, https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation")
- Modify: `README.md` lines 9 and 199 (badge and licence line: GPL-3.0-or-later, "uses UAD-ng's lists")
- Modify: `docs/fdroid/tv.cleanyour.app.yml:9` → `License: GPL-3.0-or-later`
- Modify: the About screen string if it names MIT (`grep -rn "MIT" feature app ui --include=*.xml --include=*.kt`)
- Modify: the 4 Kotlin files with a licence header (`grep -rln "SPDX-License\|Licensed under" --include=*.kt . | grep -v build`): MIT headers on upstream code stay; only headers on Bloatless-only files change

- [ ] **Step 1:** Make the edits above.
- [ ] **Step 2:** Run `grep -rn -i "MIT licen\|licence-MIT\|License: MIT" --include=*.md --include=*.yml --include=*.xml . | grep -v third_party | grep -v build` — Expected: only the kept upstream notice in THIRD-PARTY-NOTICES.
- [ ] **Step 3: Commit** `git add LICENSE THIRD-PARTY-NOTICES README.md docs/fdroid app feature ui && git commit -m "Licence: GPL-3.0-or-later (for UAD-ng's lists); upstream MIT notice kept"`

### Task 2: Converter and bundled list

**Files:**
- Create: `tools/bloatless-extras/make.py`
- Create: `tools/bloatless-extras/names.tsv` (curated short names: `package<TAB>name`, ~40 rows for the common Xiaomi/Samsung/Oppo/Facebook/Google packages, e.g. `com.xiaomi.mipicks	GetApps`, `com.miui.msa.global	MSA (system ads)`, `com.facebook.services	Facebook Services`)
- Create: `core/spec/src/main/resources/tv/cleanyour/core/spec/phone-extras.tsv` (generated)
- Create: `tools/bloatless-extras/README.md` (how to refresh: download `uad_lists.json` at a commit, run make.py with `--commit`)

**Interfaces:**
- Produces: `phone-extras.tsv`, UTF-8, first line `# uad-ng <commit> schema 1`, then one row per package, tab-separated, 6 fields:
  `package	tier	group	name	neededBy	description`
  - `tier`: `R` (Recommended) or `A` (Advanced); other tiers are dropped
  - `group`: `ADS` | `BRAND` | `PARTNER` | `GOOGLE` | `CARRIER` | `AOSP`
  - `neededBy`: comma-separated package names or empty
  - `name`, `description`: no tabs or newlines
  - rows sorted by package

Rules make.py applies (python3 `-I`, standard library only; args `uad_lists.json facts.tsv names.tsv out.tsv --commit SHA`):
- group: `ADS` if facts.tsv category is `ads` or `tracking`, or the description matches `\b(ads?|advert\w*|analytics|telemetry|tracking|tracker\w*|usage data|data collection)\b` (case-insensitive); else by UAD list: `Oem`→`BRAND`, `Misc`→`PARTNER`, `Google`→`GOOGLE`, `Carrier`→`CARRIER`, `Aosp`→`AOSP`
- name: names.tsv, else the description's first line with any `(http...)` removed if ≤ 40 chars after trimming, else the package id's last dot-segment
- description: the text after the first line when the first line became the name, else the whole text; whitespace collapsed; cut at the first sentence end after 40 chars or at 160 chars (add "…")
- package ids must match `[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+`; others are dropped with a warning

- [ ] **Step 1:** Download the pinned list to a scratch folder: `curl -sfL -o <scratch>/uad_lists.json https://raw.githubusercontent.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/61fda8b/resources/assets/uad_lists.json`
- [ ] **Step 2:** Write `make.py` and `names.tsv`, run `python3 -I tools/bloatless-extras/make.py <scratch>/uad_lists.json core/spec/src/main/resources/tv/cleanyour/core/spec/facts.tsv tools/bloatless-extras/names.tsv core/spec/src/main/resources/tv/cleanyour/core/spec/phone-extras.tsv --commit 61fda8b`
- [ ] **Step 3:** Check: `head -1` is `# uad-ng 61fda8b schema 1`; `grep -c . ` ≈ 4179 lines; `grep -P '^com\.miui\.analytics\tR\tADS\t'`, `^com\.miui\.msa\.global\tR\tADS\t`, `^com\.facebook\.appmanager\tR\tPARTNER\t`, `^com\.xiaomi\.mipicks\tR\tBRAND\tGetApps\t` each match once; `grep -c 'com.google.android.gms\b'` on column 1 is 0 (Expert, dropped); `awk -F'\t' 'NF!=6' ` prints nothing past the header.
- [ ] **Step 4: Commit** `git add tools/bloatless-extras core/spec/src/main/resources/tv/cleanyour/core/spec/phone-extras.tsv && git commit -m "Brand extras: UAD-ng list converter and the bundled phone-extras.tsv"`

### Task 3: Catalogue reader in :core:spec

**Files:**
- Create: `core/spec/src/main/kotlin/tv/cleanyour/core/spec/PhoneExtras.kt`
- Test: `core/spec/src/test/kotlin/tv/cleanyour/core/spec/PhoneExtrasTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  enum class ExtraTier { RECOMMENDED, ADVANCED }
  enum class ExtraGroup { ADS, BRAND, PARTNER, GOOGLE, CARRIER, AOSP }
  data class ExtraEntry(val pkg: PackageName, val tier: ExtraTier, val group: ExtraGroup, val name: String,
      val neededBy: List<PackageName>, val description: String)
  data class PhoneExtrasCatalog(val uadCommit: String, val entries: Map<PackageName, ExtraEntry>)
  object BundledPhoneExtras {
      const val RESOURCE = "/tv/cleanyour/core/spec/phone-extras.tsv"
      fun parse(text: String): PhoneExtrasCatalog          // requires the header, 6 fields per row, no duplicates
      val bundled: PhoneExtrasCatalog                       // lazy, from RESOURCE via resourceBytes (as BundledFactsTable)
  }
  ```

- [ ] **Step 1: Write the failing tests**
  - `parsesARow`: parse of `"# uad-ng abc1234 schema 1\ncom.x.y\tR\tADS\tX\tcom.a.b,com.c.d\tdoes x\n"` gives `uadCommit == "abc1234"` and the entry with tier RECOMMENDED, group ADS, `neededBy == listOf(PackageName("com.a.b"), PackageName("com.c.d"))`
  - `rejectsBadRows`: missing header, 5 fields, unknown tier `E`, duplicate package each throw `IllegalArgumentException`
  - `bundledIsPinned`: `BundledPhoneExtras.bundled.uadCommit == "61fda8b"`, `entries.size in 4000..4400`, `entries[PackageName("com.miui.msa.global")]!!.group == ExtraGroup.ADS`, `entries[PackageName("com.xiaomi.mipicks")]!!.name == "GetApps"`, `PackageName("com.google.android.gms") !in entries`
- [ ] **Step 2:** `./gradlew -q :core:spec:test --tests '*PhoneExtrasTest*'` — Expected: FAIL (unresolved `BundledPhoneExtras`)
- [ ] **Step 3:** Implement `PhoneExtras.kt` as specified.
- [ ] **Step 4:** Same command — Expected: PASS
- [ ] **Step 5: Commit** `git commit -am "Brand extras: the bundled catalogue reader"` (add the new files first)

### Task 4: BrandExtras rules (pure, :core:planner)

**Files:**
- Create: `core/planner/src/main/kotlin/tv/cleanyour/core/planner/BrandExtras.kt`
- Test: `core/planner/src/test/kotlin/tv/cleanyour/core/planner/BrandExtrasTest.kt`

**Interfaces:**
- Consumes: `PhoneExtrasCatalog`, `ExtraEntry`, `ExtraGroup`, `ExtraTier` (Task 3); `PhoneRoles` (`:core:probe`); `PhoneRules.CONNECTION`; `Denylist.staticReason`; `PackageState`, `EnabledState` (`:core:model`).
- Produces:
  ```kotlin
  data class ExtraRow(val entry: ExtraEntry, val neededBy: PackageName? = null)   // neededBy: blocked by this enabled app
  data class ExtraSection(val group: ExtraGroup, val rows: List<ExtraRow>)
  data class ExtrasView(val main: List<ExtraSection>, val more: List<ExtraSection>, val switchedOff: List<ExtraEntry>) {
      val listed: Set<PackageName>   // every pkg in main and more
  }
  object BrandExtras {
      // Present+enabled catalogue packages that pass refusal(), split by tier; present+disabled ones in switchedOff.
      // Empty view (no rows, no switchedOff) when roles.known is false. Sections in ExtraGroup order, rows by name.
      fun view(catalog: PhoneExtrasCatalog, packages: Map<PackageName, PackageState>, roles: PhoneRoles, self: Boolean, ownPkg: PackageName,
               ticks: Set<PackageName>): ExtrasView
      // RECOMMENDED rows of view(...ticks = emptySet()) not blocked by neededBy.
      fun defaultTicks(view: ExtrasView): Set<PackageName>
      // The app among entry.neededBy that is present, enabled and not in `plan`, or null.
      fun blockedBy(entry: ExtraEntry, packages: Map<PackageName, PackageState>, plan: Set<PackageName>): PackageName?
      // Why pkg may not be switched off or on by Brand extras, or null. Reasons (exact strings):
      // "this is Bloatless itself", "keeps this phone's connection to Bloatless" (CONNECTION, always, not only self),
      // "protected: <Denylist reason>", "used by the phone" (role holder),
      // "couldn't read which apps the phone relies on (keyboard, SMS): try again" (roles unknown),
      // "not in the brand extras list", "not on this phone"
      fun refusal(pkg: PackageName, catalog: PhoneExtrasCatalog, packages: Map<PackageName, PackageState>, roles: PhoneRoles, self: Boolean, ownPkg: PackageName): String?
  }
  ```
  A blocked RECOMMENDED row (neededBy != null under `ticks`) is placed in `more`, not `main`.

- [ ] **Step 1: Write the failing tests** (build a small catalogue in the test with `BundledPhoneExtras.parse`; packages map via a helper `state(enabled: Boolean)`):
  - `recommendedInMainAdvancedInMore`: R entry enabled → in `main`; A entry enabled → in `more`; `defaultTicks` contains only the R one
  - `onlyPresentPackages`: catalogue entry absent from `packages` → not listed, not in switchedOff
  - `disabledGoToSwitchedOff`: entry present with `EnabledState.DISABLED_USER` → in `switchedOff`, not in `listed`
  - `roleHoldersAreNeverListed`: R entry equal to `roles.sms` → not listed and `refusal(...) == "used by the phone"`
  - `connectionAndSelfAndDenylist`: `com.android.settings` in catalogue → refusal "keeps this phone's connection to Bloatless" with `self = false` too; `ownPkg` → "this is Bloatless itself"; a Denylist package → starts with "protected: "
  - `unknownRolesListNothing`: `roles.known = false` → `view.listed.isEmpty()` and `view.switchedOff.isEmpty()`
  - `neededByFollowsTheTicks`: X (R, neededBy = [Y]) and Y (R) both enabled; `view(ticks = emptySet())` has X in `more` with `neededBy == Y`; `view(ticks = setOf(X, Y))` has X in `main` unblocked; `blockedBy(X, packages, setOf(X)) == Y`; Y absent from `packages` → X never blocked
  - `emptyViewHasNoGroups`: no catalogue package present → `main` and `more` empty lists (no empty sections)
- [ ] **Step 2:** `./gradlew -q :core:planner:test --tests '*BrandExtrasTest*'` — Expected: FAIL (unresolved `BrandExtras`)
- [ ] **Step 3:** Implement `BrandExtras.kt`.
- [ ] **Step 4:** Same command — Expected: PASS
- [ ] **Step 5: Commit** `git commit -m "Brand extras: listing, ticks, neededBy and refusals"` (add files first)

### Task 5: Planner request

**Files:**
- Modify: `core/planner/src/main/kotlin/tv/cleanyour/core/planner/Planner.kt:39` (add the request)
- Modify: `core/planner/src/main/kotlin/tv/cleanyour/core/planner/DefaultPlanner.kt` (route at line ~116 next to `PhoneAction`, `PlanKind.PHONE_ACTION`; new `fun brandExtras(r)` in `Draft`)
- Test: `core/planner/src/test/kotlin/tv/cleanyour/core/planner/BrandExtrasPlanTest.kt`

**Interfaces:**
- Consumes: `BrandExtras.refusal`, `BrandExtras.blockedBy` (Task 4); `snapshot.packages`.
- Produces:
  ```kotlin
  // In PlanRequest:
  data class BrandExtras(val off: List<PackageName>, val on: List<PackageName>, val catalog: PhoneExtrasCatalog,
      val roles: PhoneRoles, val self: Boolean, val ownPkg: PackageName) : PlanRequest
  ```
  Plan: for each `off` package (in order): refusal → `refuse("${pkg}: $reason")` and stop (the whole request, as PhoneAction does); `blockedBy(entry, snapshot.packages, off.toSet())` non-null → refuse `"${pkg}: needed by ${name of blocker}"`; already disabled → no step; else `step(Op.Disable(pkg), Prior(packageState = state.enabled), GROUP_PHONE, "Switching off $name", FailurePolicy.CONTINUE)`. For each `on` package: same refusal; enabled already → no step; else `step(Op.Enable(pkg), Prior(packageState = state.enabled), GROUP_PHONE, "Switching $name back on", FailurePolicy.CONTINUE)`. `name` = `entry.name`.

- [ ] **Step 1: Write the failing tests** (use `PlannerFixtures.snapshot(extra = ...)` with system `PackageState`s and the plan helper the other phone tests use):
  - `ticksBecomeDisables`: off = [A, B] enabled → steps `[Op.Disable(A), Op.Disable(B)]`, each `Prior(packageState = EnabledState.ENABLED)`
  - `turnBackOnIsAnEnable`: on = [C] with `DISABLED_USER` → `[Op.Enable(C)]` with that prior
  - `alreadyOffIsSkippedNotFailed`: off = [A] already `DISABLED_USER` → `PlanResult.Ok` with no steps
  - `refusalsStopThePlan`: off containing a role holder → `PlanResult.Refused` whose reason contains `"used by the phone"`; one not in the catalogue → contains `"not in the brand extras list"`
  - `neededByIsRefusedUnlessBothGo`: X neededBy Y enabled: off = [X] → Refused containing `"needed by"`; off = [X, Y] → two Disables
  - `systemSwitchOnStaysRefusedInPhoneAction`: existing `PlanRequest.PhoneAction(SWITCH_ON, [C], apps = emptyList(), ...)` is still Refused with "a system app (not changed in this version)" (phase 1 rule unchanged)
- [ ] **Step 2:** `./gradlew -q :core:planner:test --tests '*BrandExtrasPlanTest*'` — Expected: FAIL
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `./gradlew -q :core:planner:test` — Expected: all PASS
- [ ] **Step 5: Commit** `git commit -m "Brand extras: the planner request (switch off, turn back on)"`

### Task 6: PhoneManageMachine

**Files:**
- Modify: `core/flows/src/main/kotlin/tv/cleanyour/core/flows/PhoneManageMachine.kt`
- Modify: `app/src/main/kotlin/tv/cleanyour/app/AppGraph.kt` (`PhoneDeps(...)`: pass `BundledPhoneExtras.bundled`)
- Test: `core/flows/src/test/kotlin/tv/cleanyour/core/flows/BrandExtrasMachineTest.kt` (reuse `PhoneMachinesTest`'s harness helpers: move `harness()`, `deps()`, `paired()` to `internal` functions in a shared `PhoneHarness.kt` in the same test folder if needed)

**Interfaces:**
- Consumes: `BrandExtras.view/defaultTicks` (Task 4), `PlanRequest.BrandExtras` (Task 5), `d.snapshots.latest(id)` for `packages`.
- Produces:
  ```kotlin
  // PhoneDeps: new last parameter with default
  val extras: PhoneExtrasCatalog = PhoneExtrasCatalog("", emptyMap())
  // PhoneManageState: new fields
  val extras: ExtrasView = ExtrasView(emptyList(), emptyList(), emptyList()),
  val extrasTicks: Set<PackageName> = emptySet(),
  // PhoneManageIntent: new
  data class ToggleExtra(val pkg: PackageName) : PhoneManageIntent
  data class ToggleGroup(val group: ExtraGroup, val more: Boolean) : PhoneManageIntent   // all rows of that section on if any is off, else all off
  data object CleanExtras : PhoneManageIntent              // PlanRequest.BrandExtras(off = extrasTicks ∩ extras.listed, on = [])
  data class TurnBackOn(val pkg: PackageName) : PhoneManageIntent   // PlanRequest.BrandExtras(off = [], on = [pkg])
  ```
  Load: after the existing reads, `packages = d.snapshots.latest(id)?.packages ?: emptyMap()`; `view = BrandExtras.view(d.extras, packages, roles, d.isSelf(phone), d.ownPkg, ticks = emptySet())`; `extrasTicks = BrandExtras.defaultTicks(view)`; then `extras = BrandExtras.view(..., ticks = extrasTicks)`. Toggles recompute `extras` with the new ticks (the machine keeps `packages` from the last load in a private field). `switchedOff` = count of distinct `Op.Disable` packages in the ledger that are disabled in `packages` (user and system alike), replacing today's count from `apps`.

- [ ] **Step 1: Write the failing tests:**
  - `loadListsAndTicksRecommended`: snapshot with R entry A and A entry B enabled → `extras.main` holds A, `extras.more` holds B, `extrasTicks == setOf(A)`
  - `noExtrasNoCard`: no catalogue package present → `extras.listed.isEmpty()` and `extrasTicks.isEmpty()`
  - `toggleExtraAndGroup`: `ToggleExtra(A)` removes A from ticks; `ToggleGroup(ExtraGroup.ADS, more = false)` ticks every ADS row in main
  - `cleanSendsTheTickedOnes`: `CleanExtras` makes the planner see `PlanRequest.BrandExtras(off = [A], on = [])` (assert on `h.planner.requests`)
  - `turnBackOnSendsOne`: `TurnBackOn(C)` → `PlanRequest.BrandExtras(off = [], on = [C])`
  - `xiaomiRefusalShowsTheNoteOnExtras`: brand "Xiaomi", run finishes `COMPLETED_WITH_SKIPS` → `lastResult == PhoneResult.FAILED` and `securitySettingsNeeded`
- [ ] **Step 2:** `./gradlew -q :core:flows:test --tests '*BrandExtrasMachineTest*'` — Expected: FAIL
- [ ] **Step 3:** Implement; wire `AppGraph.phoneDeps` with `extras = tv.cleanyour.core.spec.BundledPhoneExtras.bundled`.
- [ ] **Step 4:** `./gradlew -q :core:flows:test :app:assembleFullDebug` — Expected: PASS, build OK
- [ ] **Step 5: Commit** `git commit -m "Brand extras: Manage phone loads, ticks, cleans and turns back on"`

### Task 7: The card and the Brand extras page

**Files:**
- Modify: `feature/phone/src/main/kotlin/tv/cleanyour/feature/phone/PhoneScreens.kt` (`PhonePage.EXTRAS`; card in `PhoneMain` above the Who/Suspicious group; `ExtrasPage`)
- Modify: `feature/phone/src/main/res/values/strings.xml`
- Test: `feature/phone/src/test/...` if the module has screen tests; otherwise checked on the emulator in Task 8

**Interfaces:**
- Consumes: `PhoneManageState.extras`, `extrasTicks`, the four intents (Task 6), `ResultNote(state)` (exists).

Copy (exact):
- `extras_card_title` "Clean brand extras"
- `extras_card_body` "{count, plural, one {# app} other {# apps}} from {brand} and others you can switch off safely. Ads, tracking and apps you didn't ask for." (`brand` = `phone.facts.manufacturer`, capitalised)
- `extras_card_button` "Review and clean"
- `extras_title` "Brand extras"
- `extras_sub` "{ticked} of {total} apps ticked · all can be put back"
- group names: ADS "Ads and tracking", BRAND "{brand} apps", PARTNER "Partner apps", GOOGLE "Google extras", CARRIER "Carrier apps", AOSP "Android extras"
- `extras_more` "More · check first"
- `extras_needed_by` "Needed by {app}"
- `extras_button` "{count, plural, one {Switch off # app} other {Switch off # apps}}"
- `extras_off_title` "Switched off"
- `extras_turn_on` "Turn back on"

Layout (mockup A): card shown only when `extras.listed` is not empty, count = `extrasTicks.size`. Page: title, sub, `main` sections as rows (tick, group name, count, first three names joined with ", " plus "…"); a row opens to its apps (tick, name, description, package id small); "More · check first" with `more` sections the same way, a blocked row shows `extras_needed_by` and its tick is disabled; "Switched off" list with "Turn back on" per row; bottom button `extras_button` enabled when `extrasTicks` not empty and not busy; `ResultNote(state)` under the button.

- [ ] **Step 1:** Implement the page and the card.
- [ ] **Step 2:** `./gradlew -q :feature:phone:testDebugUnitTest :app:assembleFullDebug` — Expected: PASS
- [ ] **Step 3: Commit** `git commit -m "Brand extras: the card and the page"`

### Task 8: Emulator check, version 1.2.0, release

**Files:**
- Modify: `app/build.gradle.kts` (archivesName `bloatless-1.2.0`, `versionCode = 120`, `versionName = "1.2.0"`, add "1.2.0: brand extras (UAD-ng lists), GPL-3.0-or-later" to the version comment)
- Modify: `CHANGELOG.md` (1.1.1, 1.1.2, 1.2.0 entries)

- [ ] **Step 1:** Start the emulator (`~/Library/Android/sdk/emulator/emulator -avd bloatless_phone` in the background), install the debug APK, open This phone: the card lists Google extras present on the emulator (e.g. `com.google.android.apps.youtube.music` if UAD has it as R/A); open the page, untick one, tap Switch off; check with `adb shell pm list packages -d` that exactly the ticked ones are disabled; "Turn back on" one and check it is enabled; Undo everything turns the rest back on. Screenshot the card and the page.
- [ ] **Step 2:** `./gradlew -q test` — Expected: no failures.
- [ ] **Step 3:** Bump the version, `./gradlew -q :app:assembleFullRelease`, verify the signer digest `2358ee3e...` with `apksigner verify --print-certs`, copy to `~/Desktop/ajim/bloatless-1.2.0.apk`.
- [ ] **Step 4: Commit** `git commit -am "Bloatless 1.2.0: brand extras"`
