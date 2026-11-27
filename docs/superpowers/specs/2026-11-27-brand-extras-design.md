# Bloatless for phones, phase 3: Brand extras (design)

Date: 2026-11-27. Status: for Ajim's approval (builder check done). Follows
`2026-11-27-phones-and-tablets-design.md` (phase 1, shipped in 1.1.0 to 1.1.2).

## Why

A friend tested 1.1.1 on his phone and said Bloatless "doesn't clean the phone". He was right:
phase 1 only acts on apps the person installed (Suspicious apps, Who showed that ad, Block ads,
sideload switch). The brand's own bloat (Xiaomi GetApps, MSA, Analytics, Mi Video, Facebook
services, Samsung and Oppo extras...) is untouched, while the start screen already promises
"the brand's extras". Phase 3 makes that promise true.

Users: Ajim and his friends first (they like to see what is switched off), other people later
(they want one button). Design A from the mockup serves both: one button, with the details one
tap away.

## Goals

1. On the phone's Manage screen, a card **"Clean brand extras · N apps"** when the phone has brand
   extras that are still switched on. It sits above "Who showed that ad?" and "Suspicious apps".
   No card when N is 0.
2. A **Brand extras** screen (mockup option A, `.superpowers/brainstorm/.../brand-extras-layout.html`):
   - groups, each a row with a tick, a count and a few app names; a group opens to its apps, each
     with its own tick and a one-line description:
     - **Ads and tracking**: UAD packages whose category is `ads` or `tracking` in our `facts.tsv`,
       or whose UAD description matches an ad/analytics/telemetry/tracking keyword list. This
       only decides the group: the UAD tier still decides the tick and whether it is shown, and
       a package that is only in `facts.tsv` (not in UAD) is not listed. *(my call: nothing
       unvetted for phones gets ticked)*
     - **Brand apps**: UAD list `Oem` (named after the phone's brand: "Xiaomi apps", "Samsung apps")
     - **Partner apps**: preinstalled third-party stubs and services (Facebook services,
       Netflix stub, Booking...): UAD `Misc`
     - **Google extras**: UAD `Google`
     - **Carrier apps**: UAD `Carrier`
     - UAD `Aosp` entries go into Brand apps' screen under their own small heading only if ticked
       Recommended; otherwise into More
   - a separate unticked section **"More · check first"**: every UAD `Advanced` entry present on
     the phone, same group-then-app layout
   - one button **"Switch off N apps"** (N = ticked apps)
   - the subtitle says "N of M apps ticked · all can be put back"
   - a **"Switched off"** section at the bottom: the brand extras on the phone that are switched
     off (by Bloatless or before), each row with **"Turn back on"**, which switches that one
     app back on (`Op.Enable`, `PhoneVerb.SWITCH_ON` allowed for system packages that are in the
     bundled list; the phase 1 "a system app" refusal stays for every other system package).
     *(Ajim, 2026-11-27: one app can come back without Undo everything)*
3. Ticks: UAD `Recommended` ticked, `Advanced` unticked under More, `Expert` and `Unsafe` never
   shown. Only packages present and enabled on the phone are listed.
4. Action: **Switch off only** (`pm disable-user --user 0`, the existing `Op.Disable`), never
   uninstall, for system and vendor packages. Undo everything (existing) switches them back on.
   The Manage screen's "switched off" count includes them.
5. Works for every brand UAD covers, from day one (counts on 2026-11-27: Samsung 820 packages,
   Oppo/Realme/OnePlus 429, Huawei/Honor 324, Xiaomi 230, Vivo 149, Google 374; 5,399 in all).
6. Bloatless becomes **GPL-3.0-or-later** (needed to ship UAD's lists; Ajim chose "or later",
   like UAD-ng) for the whole repo, including the TV launcher and curtain built from it:
   `LICENSE` replaced, the upstream
   MIT notice kept in `THIRD-PARTY-NOTICES` with UAD-ng added, README badge and licence line,
   `docs/fdroid/*.yml` `License: GPL-3.0-or-later`, the About screen if it names a licence; the
   code from upstream keeps its MIT notice.

## Non-goals

- Uninstalling system apps (even for user 0), root, ADB over USB.
- Downloading lists at run time (later: through the signed module index, see Approaches).
- Expert/Unsafe entries, per-app "why is this safe" pages, community voting.
- TVs: the TV profiles and flows are unchanged.
- Re-switching-off after an OTA update turns apps back on (a later "leftovers" check for phones).

## Anti-goals (a failure even if it "works")

- Anything that breaks calls, SMS, OTP or banking notifications, the keyboard, the camera, the
  phone's own Settings, Wireless debugging, or Bloatless's own connection. These rules beat UAD:
  - the phone's role holders (keyboard, SMS, dialer, launcher, assistant) are never listed
  - `PhoneRules.CONNECTION` packages (settings, shell, systemui, adbd, gms, android) are never
    listed, on self-mode and on another phone alike
  - the static `Denylist` is never listed
  - Bloatless itself is never listed
  - a package that UAD says is `neededBy` an app that is present, switched on and not in the same
    plan is not ticked (it moves to More, unticked, with "needed by <app>"). The rule is worked
    out again as ticks change (tick both and both go), by the planner from the request's package
    list and the phone's enabled packages; UAD's `dependencies` field is not used (switching off
    X does not break what X depends on). *(my call)*
  - when roles could not be read (`PhoneRoles.known == false`) the screen shows nothing to tick
    and says to try again (the phase 1 rule)
- A tick the person did not see: nothing is switched off unless its group row, with its tick,
  its count and its first names, was on the screen at the tap, and the app itself would be shown
  ticked if the group were opened. The request carries the exact package list; the planner
  switches off only those. *(builder's question; my call: a ticked group row is consent for the
  apps it counts, so the one button stays one button)*
- A silent failure: a package the phone refuses (Xiaomi without "USB debugging (Security
  settings)", a device admin) is reported, with the existing Xiaomi note where it applies.

## Constraints

- Phase 1 code and its safety rules stay (PhoneRules, Denylist, roles, ledger, Undo everything,
  restore point / snapshot before the first change).
- The planner stays pure and is the only place that turns a request into ops; the engine,
  renderer and pm-write guard are unchanged (`Op.Disable` already exists and is golden-tested).
- Phone mode reads today only `pm list packages -3`; brand extras are system packages, so the
  probe must also read system packages with their enabled state.
- Ajim has no Android phone; testing is the Android 15 emulator plus friends' phones (Xiaomi
  HyperOS likely first). The emulator has Google packages only, so per-brand behaviour is
  checked with fixtures from UAD and, later, friends' dumps.
- GPL-3.0: UAD-ng's list is GPL-3.0 ("or later"). The app's source must be public for anyone
  who gets the APK (repo `theonlyajim/bloatless` on GitHub). Signing keys and index keys stay
  private.

## Approaches

The list can reach the app three ways:

1. **Bundled in the APK** (chosen). A script in `tools/` turns UAD's `uad_lists.json` into one
   compact resource (Recommended and Advanced only, our group per package, description trimmed).
   Offline, and what ships is what was tested. New lists need an app release; APK grows by a few
   hundred KB.
2. Download from UAD's GitHub at run time. Always fresh, but needs the network and a wrong
   Recommended upstream reaches phones unreviewed. Rejected: against the app's safety rules.
3. Through the existing signed module index (minisign, `tools/bloatless-index`). Updates without
   a release, still signed with Ajim's key. More work now (index format, `make.py`, signature
   checks for a new file type). Kept possible: the resource format carries a version and the
   reader takes any source, so phase 3b can move to it.

Screen: mockup A (one button, groups, details one tap away) chosen over B (one long list).
Licence: GPL-3.0 with UAD's list chosen over MIT with lists written from scratch.

## Names

`PhoneApp.label` is null today and no cheap `pm`/`dumpsys` line gives system apps' labels. Each
app row shows a short name and UAD's one-line description: the short name comes from a small
curated `name` column the converter carries for the common packages (GetApps, MSA, Mi Video,
Facebook services...), else the package id's last part made readable ("com.miui.videoplayer" ->
"videoplayer"). The package id is shown small under it. *(my call: the phone's own labels would
need a much bigger probe; can come later)*

## Decided parts of the how

- Source pinned: the converter records the UAD-ng commit it read, like `profile-meta.json`'s
  `upstreamCommit`; the bundled file says which.
- Grouping as in Goals 2; the "Ads and tracking" pull-out uses `facts.tsv` categories first, then
  the keyword list, and is pinned by a test on a few known packages (com.miui.analytics,
  com.miui.msa.global, com.facebook.appmanager...).
- Only `Op.Disable` with the existing `Prior(packageState)`; the existing switch-off check and
  Undo everything apply.
- English UI text, "Bloatless by Ajim".

## Left to the builder

- Where the resource lives (likely `core/spec` resources next to `facts.tsv`) and its exact
  format; a test that the bundled file matches the converter's output.
- The new probe read for system packages (one `pm list packages -s` with `-d`/`-e`, or the
  `dumpsys package packages` output 1.1.2 already reads) and how PhoneApp grows (or a new
  type) so system packages can be planned without loosening the "user apps only" rule for the
  phase 1 verbs.
- The PlanRequest shape for "switch off these brand extras" (a new request or a PhoneAction
  variant), keeping every refusal above inside the planner.
- The keyword list, and the `Aosp` placement details.
- Tests: converter, grouping, ticks per tier, every anti-goal refusal, a plan that only holds
  `Op.Disable` for ticked present enabled packages, the card count, screenshots for the new
  screens.
