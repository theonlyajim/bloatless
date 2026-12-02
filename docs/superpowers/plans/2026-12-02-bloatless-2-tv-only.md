# Bloatless 2.0.0 (TV only, Glass by default, calm look, credits) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bloatless becomes the TV app again (phone work archived in git), MIT again, a cleaned TV gets the Glass look, the phone app gets the calm light look with the new logo, and App settings gets Gopal's credits.

**Architecture:** Every phone change since the phone plan lives in commits `3188a18f..af8ae5b2`; the code (not the docs) is restored to `3188a18f` in one step after an archive branch and tag, which also brings back MIT. On top: Setup's look fallback becomes the Glass style with the Navy (`glass`) picture; the `:ui:design` colour tokens become look B with the theme following the system; a logo composable and new launcher icon; Manage and Done copy; a Credits sheet in App settings.

**Tech Stack:** Kotlin, Jetpack Compose, Roborazzi screenshots, Gradle with `JAVA_HOME=~/.local/bloatless-toolchain/jdk`.

**Spec:** `docs/superpowers/specs/2026-12-02-bloatless-2-tv-only-design.md`

## Global Constraints

- No change to what a TV switches off, the restore point, Undo everything, or the TV launcher (`tv/launcher`).
- Licence MIT (the Clean Your TV app's MIT text); upstream notices kept.
- Glass = existing `StyleId.GLASS` ("glass") with gallery picture `"glass"` (shown "Navy"); no new catalogue theme; the Glass style's keys unchanged.
- Colours, light: bg `#F6F5F2`, cards `#FFFFFF` with no visible border, accent/primary `#13896D`, text `#1D2321`. Dark: same layout, accent/primary `#3FCF9C`. Theme follows the phone (`isSystemInDarkTheme()`).
- Copy (exact): Manage button "Clean again"; Done (new home screen on) title "Your TV is clean", line "{count} things switched off. Glass look on. Change it any time under Home screen.", button "Try another look"; Credits: "🐀 Tikus makmal: Hamdan a.k.a Gopal", "Tested every build so your TV didn't have to.", "No TVs were harmed. Gopal's TV, on the other hand…", "Made by Ajim. Built on Clean Your TV (MIT). Thanks to its makers."
- Words "Look" and "Home screen" stay; nothing renamed "Theme".
- Version 2.0.0, versionCode 200.
- Nothing pushed or published.

## Review Focus

- Setup again on a TV that already shows a Bloatless look (from this or another phone): the TV keeps its look; Glass is only for a TV with no look of ours. Test in Task 2 (`aTvWithItsOwnLookKeepsIt`).
- The Glass look cannot be sent (encoding or push fails): Setup finishes as today, look unchanged, the existing "look failed" Done text. Test in Task 2 (`aFailedGlassLookIsTheOldLookFailedPath`).
- An install that still has saved phone records (`phones/...` documents) from 1.1–1.3: the app starts and lists TVs only. Test in Task 1 (`savedPhonesAreIgnored`).
- Dark mode and 200 % font: the logo row and stat tiles stay readable. Covered by the `_dark` and `_font200` screenshot variants recorded in Tasks 3–6, viewed by eye in Task 7.
- Done variants other than "new home screen on" (helper mode, TV keeps its home, partial, put back, nothing changed, look failed) keep today's text. Test in Task 5 (`otherDoneVariantsKeepTheirText`).

---

### Task 1: Archive the phone work and restore the TV-only code (MIT again)

**Files:**
- Restore from `3188a18f`: every path changed in `3188a18f..HEAD` except `docs/`, `.gitignore` and `CHANGELOG.md`
- Delete: every file added in `3188a18f..HEAD` outside `docs/` (includes `feature/phone/`, `tools/bloatless-extras/`, `core/spec/.../phone-extras.tsv`, phone flows/probe/planner files, golden files and screenshots added for phones)
- Test: `core/flows/src/test/kotlin/tv/cleanyour/core/flows/TvOnlyTest.kt` (new)

- [ ] **Step 1:** `git branch phones-archive af8ae5b2 && git tag v1.3.0-phones af8ae5b2`
- [ ] **Step 2:** Restore and delete:
  ```bash
  git diff --name-only --diff-filter=AR 3188a18f HEAD -- . ':!docs' | xargs git rm -q
  git diff --name-only --diff-filter=MD 3188a18f HEAD -- . ':!docs' ':!.gitignore' ':!CHANGELOG.md' | xargs git checkout 3188a18f --
  ```
- [ ] **Step 3: Write the test** `TvOnlyTest.savedPhonesAreIgnored`: with a `MemoryDocuments`/the Harness documents holding a `phones/448edb3ba88ee5c1/tv.json` document, `DocumentTvRepository(h.documents)` loads and `tvs.value` holds only the TV documents (assert size equals the TV docs written, and no id `448edb3ba88ee5c1`).
- [ ] **Step 4:** `./gradlew -q test :app:assembleFullDebug` — Expected: no failures, build OK; then `grep -rIl -E "PhoneManage|BrandExtras|PhoneExtras|qrcodegen|PairingCodeNotification|GPL" --include='*.kt' --include='*.kts' --include='*.toml' --include='*.xml' --include='*.md' . | grep -v -E '^./(docs|third_party|build)/|/build/'` prints nothing except `CHANGELOG.md`.
- [ ] **Step 5: Commit** `git commit -m "Bloatless 2.0: TV only again (phone work kept in phones-archive / v1.3.0-phones), MIT again"`

### Task 2: Glass is Setup's default look

**Files:**
- Modify: `core/flows/src/main/kotlin/tv/cleanyour/core/flows/SetupMachine.kt` (`lookChoice(draft)` ~line 1137 and where it is used, ~963 and ~1022)
- Modify: `core/flows/src/main/kotlin/tv/cleanyour/core/flows/HomeScreenMachine.kt` (companion: add the constant)
- Test: `core/flows/src/test/kotlin/tv/cleanyour/core/flows/GlassDefaultTest.kt` (new, using the Setup Harness the other `SetupMachine*Test`s use)

**Interfaces:**
- Produces: `HomeScreenMachine.GLASS_CHOICE: HomeChoice = HomeChoice(dock = emptyList(), themeId = null, picture = "glass", style = StyleId.GLASS.id)` (new form: `isNew` is true); Setup uses it when `lookChoice(draft)` is null **and** the TV shows no look of ours (`lookContext.tv == null`).

- [ ] **Step 1: Write the failing tests:**
  - `aFirstSetupSendsTheGlassLook`: a TV this phone never customised, Setup runs to Done; the saved `HomePrefs` choice for the TV has `style == "glass"` and `picture == "glass"`, and the plan's pushed config holds the Glass style's keys (`glass_style` present as the Glass style writes it)
  - `aTvWithItsOwnLookKeepsIt`: the snapshot's launcher overlay already holds a Bloatless look (as `LookChoiceTest` builds one) → the saved choice is that look, not Glass
  - `aSavedLookIsKept`: `HomePrefs` holds a choice with style "calm" → Setup keeps "calm"
  - `aFailedGlassLookIsTheOldLookFailedPath`: the look push fails (as the existing look-failed test fakes it) → Done is the existing look-failed variant
- [ ] **Step 2:** `./gradlew -q :core:flows:test --tests '*GlassDefaultTest*'` — Expected: FAIL (first test: style is null / "default")
- [ ] **Step 3:** Implement the constant and the fallback.
- [ ] **Step 4:** `./gradlew -q :core:flows:test` — Expected: PASS (update any existing test that pinned the Classic default, ledgering each)
- [ ] **Step 5: Commit** `git commit -m "Setup: Glass (with the Navy picture) is the default look for a TV with no look of ours"`

### Task 3: Look B tokens, theme follows the phone

**Files:**
- Modify: `ui/design/src/main/kotlin/tv/cleanyour/ui/design/theme/Color.kt` (`LightCytColors`, `DarkCytColors` accents)
- Modify: `app/src/main/kotlin/tv/cleanyour/app/MainActivity.kt:38` (`CytTheme(darkTheme = isSystemInDarkTheme())`)
- Test: `ui/design/src/test/kotlin/tv/cleanyour/ui/design/CalmColoursTest.kt` (new); re-record all Roborazzi baselines

**Interfaces:**
- Produces: `LightCytColors` with `bg = 0xFFF6F5F2`, `surface1 = 0xFFFFFFFF`, `surface2 = 0xFFFFFFFF`, `surface3 = 0xFFEDEBE6`, `outline = Color.Transparent`, `rim = Color.Transparent`, `textPrimary = 0xFF1D2321`, `primary = accent = highlightRing = 0xFF13896D`, `highlightRim = 0xCC13896D`; `DarkCytColors` with `primary = accent = highlightRing = 0xFF3FCF9C`, `onPrimary = 0xFF06261C`, `highlightRim = 0xCC3FCF9C`.

- [ ] **Step 1: Write the failing test** `CalmColoursTest`: asserts the light values above (`bg`, `surface1`, `accent`, `textPrimary`, `outline == Color.Transparent`) and the dark `accent == Color(0xFF3FCF9C)`; and a contrast check `contrast(LightCytColors.primary, LightCytColors.onPrimary) >= 4.5` and `contrast(DarkCytColors.primary, DarkCytColors.onPrimary) >= 4.5` (WCAG relative luminance, a small helper in the test).
- [ ] **Step 2:** `./gradlew -q :ui:design:testDebugUnitTest --tests '*CalmColoursTest*'` — Expected: FAIL
- [ ] **Step 3:** Change the tokens and MainActivity.
- [ ] **Step 4:** `./gradlew -q recordRoborazziDebug test` — Expected: baselines re-recorded, tests PASS; look at `feature/manage/src/test/screenshots/manage_clean_light.png` and `_dark.png`
- [ ] **Step 5: Commit** `git commit -m "Look B: calm light colours, the theme follows the phone"`

### Task 4: The logo and the app icon

**Files:**
- Create: `ui/design/src/main/res/drawable/bl_logo.xml` (vector, 38×34 viewport: rounded TV outline `rect 2.5,3 33×22 r6` stroke 2.6, stand line `14–24 at y30.5`, bold "b" as a path centred at x17, sparkle 4-point star at (26.5, 11.4), all `?attr`-free, tinted at use)
- Create: `ui/design/src/main/kotlin/tv/cleanyour/ui/design/component/BloatlessLogo.kt`
- Modify: `ui/design/src/main/res/drawable/cyt_ic_launcher_foreground.xml`, `cyt_ic_launcher_monochrome.xml` (the same mark, white, inside the adaptive 108dp safe zone), `cyt_ic_launcher_background.xml` (`#13896D`)
- Modify: the Manage header in `feature/manage/src/main/kotlin/tv/cleanyour/feature/manage/ManageScreens.kt` (~line 120, the title row with `dash_by`)

**Interfaces:**
- Produces: `@Composable fun BloatlessLogo(modifier: Modifier = Modifier, size: Dp = 30.dp, tint: Color = CytTheme.colors.accent)` — the mark from `bl_logo.xml`, `contentDescription = null` (the word "Bloatless" next to it is the label).

- [ ] **Step 1:** Draw the vectors (the "b" as a path, not text) and the composable; put the logo left of "Bloatless" in the Manage header, "by Ajim" under the word.
- [ ] **Step 2:** `./gradlew -q :feature:manage:recordRoborazziDebug :app:assembleFullDebug` — Expected: OK; view `manage_clean_light.png`, `_dark.png`, `_font200.png`: logo beside the title, readable.
- [ ] **Step 3: Commit** `git commit -m "The Bloatless logo (TV with a b and a sparkle) and the app icon"`

### Task 5: Manage and Done copy, "Try another look"

**Files:**
- Modify: `feature/manage/src/main/res/values/strings.xml:37` (`manage_clean_again` → "Clean again")
- Modify: `feature/setup/src/main/kotlin/tv/cleanyour/feature/setup/SetupScreens.kt` (`DoneScreen` ~line 899: the new-home-screen-on variant)
- Modify: `feature/setup/src/main/res/values/strings.xml` (new strings below)
- Modify: `app/src/main/kotlin/tv/cleanyour/app/AppRoot.kt` (the Done entry: route the new action to the TV's Home screen flow, the same route Manage's Home screen row opens)
- Test: `feature/setup/src/test/kotlin/tv/cleanyour/feature/setup/DoneCopyTest.kt` (new, Compose UI test like the module's others) and re-recorded `done_*` shots

**Interfaces:**
- Produces: `SetupActions.onTryAnotherLook: () -> Unit` (default no-op); strings `done_clean_title` "Your TV is clean", `done_clean_line` "{count, plural, one {# thing} other {# things}} switched off. Glass look on. Change it any time under Home screen.", `done_try_another` "Try another look".

- [ ] **Step 1: Write the failing tests:**
  - `cleanDoneSaysGlassAndOffersAnotherLook`: `DoneScreen` with the `done_finished` sample state (new home screen on, 23 switched off) shows "Your TV is clean", "23 things switched off. Glass look on. Change it any time under Home screen." and a "Try another look" button whose click calls `onTryAnotherLook`
  - `otherDoneVariantsKeepTheirText`: the helper, keeps-own-home and look-failed sample states do not show "Glass look on" nor "Try another look", and still show their current titles
- [ ] **Step 2:** `./gradlew -q :feature:setup:testDebugUnitTest --tests '*DoneCopyTest*'` — Expected: FAIL
- [ ] **Step 3:** Implement the variant, strings, action and AppRoot route; change `manage_clean_again`.
- [ ] **Step 4:** `./gradlew -q :feature:setup:recordRoborazziDebug :feature:manage:recordRoborazziDebug test :app:assembleFullDebug` — Expected: PASS
- [ ] **Step 5: Commit** `git commit -m "Done: 'Your TV is clean', Glass look on, Try another look; Manage: Clean again"`

### Task 6: Credits in App settings

**Files:**
- Modify: `feature/manage/src/main/kotlin/tv/cleanyour/feature/manage/ManageScreens.kt` (~line 560: a "Credits" row above Licences opening a sheet; `CreditsContent()` next to `LicencesContent()`)
- Modify: `feature/manage/src/main/res/values/strings.xml`
- Test: `feature/manage` screenshot test: a new shot `appsettings_credits`

**Interfaces:**
- Produces: `internal fun ColumnScope.CreditsContent()`; strings `appsettings_credits` "Credits", `credits_lab_rat` "🐀 Tikus makmal: Hamdan a.k.a Gopal", `credits_line1` "Tested every build so your TV didn't have to.", `credits_line2` "No TVs were harmed. Gopal's TV, on the other hand…", `credits_made` "Made by Ajim. Built on Clean Your TV (MIT). Thanks to its makers."

- [ ] **Step 1:** Add the row, sheet and strings; add the `appsettings_credits` shot (sheet open, like `appsettings_licences`).
- [ ] **Step 2:** `./gradlew -q :feature:manage:recordRoborazziDebug :feature:manage:testDebugUnitTest` — Expected: PASS; view `appsettings_credits_light.png`
- [ ] **Step 3: Commit** `git commit -m "Credits: Tikus makmal Hamdan a.k.a Gopal"`

### Task 7: 2.0.0, check and release build

**Files:**
- Modify: `app/build.gradle.kts` (archivesName `bloatless-2.0.0`, `versionCode = 200`, `versionName = "2.0.0"`, version comment "2.0.0: TV only again, Glass by default, calm look, credits.")
- Modify: `CHANGELOG.md` (2.0.0 entry: phones and tablets removed (kept in git for later), MIT again, Glass by default, new look and logo, credits)

- [ ] **Step 1:** `./gradlew -q test` — Expected: no failures.
- [ ] **Step 2:** Install the debug APK on the emulator (`bloatless_phone`, light and dark system theme): the app opens to the TV list (no chooser), Manage of the saved Mi TV shows the logo and "Clean again", App settings › Credits shows the four lines; screenshot each.
- [ ] **Step 3:** Bump the version, `./gradlew -q :app:assembleFullRelease`, check `apksigner verify --print-certs` shows `2358ee3e…`, copy to `~/Desktop/ajim/bloatless-2.0.0.apk`.
- [ ] **Step 4: Commit** `git commit -am "Bloatless 2.0.0"`
