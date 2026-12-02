# Bloatless 2.0.0: TV only, Glass by default, a calmer look (design)

Date: 2026-12-02. Status: for Ajim's approval. Replaces the phone work of 1.1.0 to 1.3.0.

## Why

The phone and tablet part (1.1.0 to 1.3.0: self-mode, another phone, Suspicious apps, Brand extras,
6-digit and QR pairing) grew too complicated. Ajim wants Bloatless to be the TV app again, done well,
and may try phones again later. Testers also want the TV to look good straight after cleaning, and the
phone app to look cleaner and prettier. Hamdan a.k.a Gopal, who tested every build (and whose TV went
black for a moment after a home app was removed), gets a credit.

## Goals

1. **TV only.** The phone and tablet features are removed from the code:
   - before removing, the current state is kept as branch `phones-archive` and tag `v1.3.0-phones`
     (pushed together with the 2.0.0 work only when Ajim pushes)
   - removed: `:feature:phone`, the start chooser ("What do you want to clean?"), the phone flows in
     `:core:flows` (PhoneConnectMachine, PhoneManageMachine, PhoneAccess, PhoneRepository, BlockAds for
     phones, Suspicion, SelfAdbDiscovery, MergedDiscovery, the pairing notification), the phone probe
     and parsers, the phone planner requests and rules (PhoneAction, BrandExtras, PhoneRules, PhoneVerb),
     the Wireless debugging pairing and TLS connect used only by phones, the bundled `phone-extras.tsv`,
     `tools/bloatless-extras`, the `qrcodegen` dependency, `DeviceKind` phone values if nothing else
     needs them
   - the app opens straight to the TV flow, as before 1.1.0
   - phone records already saved on a phone (`phones/...` documents) are ignored without an error and
     never shown
2. **MIT again.** LICENSE back to the MIT text of the Clean Your TV app; the GPL and UAD-ng notes removed
   from THIRD-PARTY-NOTICES, README, CONTRIBUTING, docs/fdroid and the About strings; the upstream notices kept.
3. **Glass by default.** The app's existing **Glass style** (`StyleId.GLASS`, shown as "Glass" in the
   picker) with upstream's Glass wallpaper (gallery picture `glass`, shown as "Navy") becomes Setup's
   default look, as a new-form look choice, so a cleaned TV gets it with no extra step. No new catalogue
   theme and no change to the Glass style's keys (so TVs already on Glass are sent the same as before);
   upstream's cinematic shelf is not part of it. The dock keeps Bloatless's own app choice. The person can
   change the look afterwards as today. *(builder's question; my call: one thing called Glass, no TV-side
   change for existing Glass TVs)*
4. **Done screen.** When the new home screen is on: "Your TV is clean", "N things switched off. Glass look
   on. Change it any time under Home screen.", the TV preview, a "Try another look" button that opens
   Manage's Home screen flow for this TV (it reconnects; debugging is already off at Done), then Done.
   Every other Done variant (helper mode, TV keeps its own home screen, partial, home put back, nothing
   changed, look failed) keeps today's text. The restore point and restart lines stay. The app keeps its
   words "Look" and "Home screen"; nothing is renamed "Theme". *(builder's questions; my calls)*
5. **Look B, "Calm and light"** across the whole phone app, through the design tokens in `:ui:design`:
   off-white background `#F6F5F2`, white cards with no borders, more spacing, one green accent
   `#13896D`, text `#1D2321`. Dark mode follows the phone's setting: the same layout in dark greys with
   accent `#3FCF9C`. The TV main screen (Manage) and the Done screen get the mockup's layout: logo and
   "Bloatless" with "by Ajim", the connection chip, the TV preview, the three stat tiles it has today
   (switched off, came back on, restore point), the main button ("Run Setup again" becomes "Clean again",
   label only), two-column tiles for Home screen, Prayer times, Switched off and Restore point (as today).
   Every other Manage row stays (Cards and modules, better switched back on, leftovers, TV settings, Block
   ads, restarts held, the offline banner, add another TV, the level), restyled as one list under the
   tiles. *(builder's question; my call: no TV feature disappears)*
6. **Logo 3:** a rounded TV outline on a stand with a bold "b" on the screen and a small sparkle beside it
   (`.superpowers/brainstorm/.../logo-tv-b.html`, option 3). Used next to "Bloatless" on the main screen
   and as the app's launcher icon (adaptive icon: green background, white mark).
7. **Credits** in App settings, a new "Credits" section:
   - 🐀 **Tikus makmal: Hamdan a.k.a Gopal**
   - "Tested every build so your TV didn't have to."
   - "No TVs were harmed. Gopal's TV, on the other hand…"
   - then "Made by Ajim. Built on Clean Your TV (MIT). Thanks to its makers."
8. **Version 2.0.0** (versionCode 200), changelog entry.

## Non-goals

- New TV features, new languages, new looks other than Glass.
- Changing the TV launcher itself (tv/launcher), the clean-up lists, or the TV safety rules.
- Publishing: no push, release upload or store listing unless Ajim asks.

## Anti-goals

- Any change to what gets switched off on a TV, or to the restore point and Undo everything.
- A TV left with a broken home screen because the Glass look failed: if the look cannot be applied,
  Setup finishes as today with the TV's look unchanged and says so.
- Leaving dead phone code or strings behind that still ships in the APK.

## Approaches (decided in chat)

- Removing phones: **delete from the code, keep a git archive** (chosen) over hiding behind a switch
  (keeps the complexity) or deleting with no archive (nothing to come back to).
- Licence: **MIT** (chosen) over keeping GPL; GPL was only needed for UAD-ng's phone lists and the GPL
  commits were never pushed.
- Look: **B, calm and light** (chosen) over A (Glass-style app) and C (bold and warm).
- Logo: **TV with a "b" and a sparkle** (option 3).

## Left to the builder

- The exact module and file deletions, keeping every TV test green; whether the Wireless debugging
  pairing code is used by TVs (Google TV pairing) and so must stay.
- How the Glass look is bundled (like the other upstream themes in `BundledSources`) and wired as
  `HomeScreenMachine.DEFAULT_LOOK` or Setup's own default, with EarlierLook still remembering the TV's
  look before.
- Token values for dark mode beyond the two accents, and re-recording every screenshot baseline.
- The launcher icon assets (vector drawable + adaptive icon).
