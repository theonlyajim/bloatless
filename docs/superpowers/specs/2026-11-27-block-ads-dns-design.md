# Block ads (Private DNS) — short design

Date: 2026-11-27. Status: approved approach (C), awaiting doc approval.

## Intent
Ajim wants TVs set up with Bloatless to have "no silly ads": pop-ups, banners in free apps, and
the TV maker's sponsored tracking. Privacy and family filtering are not the goal. YouTube ads are
out of scope: DNS cannot block them without breaking video; SmartTube (Apps to add) covers that,
and the UI says so.

## Goals
- One switch, **Block ads**, that sets the TV's Private DNS to AdGuard DNS (`dns.adguard-dns.com`).
- In Setup → Customise, and in Manage (to turn it on or off later).
- Off by default.
- Undo everything and switching it off put the TV's own DNS settings back.

## Non-goals
- A provider picker or custom hostname in the UI (later; see Approaches).
- Blocking YouTube ads. Any blocking on the phone.

## Anti-goals
- A TV left without internet. If the TV cannot reach AdGuard DNS after the switch, Bloatless puts the
  old settings back on its own and says why.

## Constraints
- Android 9 (SDK 28) and later only: the switch is not offered on older TVs.
- Every TV write goes through the planner, renderer allowlist and journal, like the other writes.

## Approaches
- **A.** One switch, AdGuard DNS fixed. Simplest for people; no choice.
- **B.** A provider picker (AdGuard, AdGuard Family, Mullvad, custom). Flexible, but most people
  cannot tell the providers apart.
- **C. (picked)** A in the UI, with the hostname kept as data (one constant and the stored choice),
  so a Family option or custom hostname later is a small change. Ajim picked C.

## Decided
- New `SettingKey`s (GLOBAL): `private_dns_mode` with shape `^(off|opportunistic|hostname)$`, and
  `private_dns_specifier` with a hostname shape (lowercase letters, digits, dots and hyphens, at most
  253 characters).
- On: `private_dns_specifier = dns.adguard-dns.com`, then `private_dns_mode = hostname`. Off: both
  back to their priors (the existing SettingsPut inverse; null prior deletes the setting).
- `WizardDraft.blockAds: Boolean = false`, persisted like `apps`.
- Customise row (English UI): "Block ads" with the line "Blocks ads and trackers in apps for the
  whole TV (AdGuard DNS). YouTube ads stay: use SmartTube for those."
- After the switch, a check that the TV still reaches the internet; on failure the two settings go
  back and Done/Manage says "Block ads was turned off: the TV could not reach AdGuard DNS".

## Left to the builder
- The check itself: prefer what Android already knows (`dumpsys connectivity`: the network validated
  and private DNS not broken), with a short timed retry while it settles; fall back to a DNS lookup
  from the shell if that output is not readable on a firmware.
- Where the switch sits in Manage (next to the Home screen rows is the expectation) and the Play
  build (the switch needs no download, so it can stay in both builds).
- Tests: renderer goldens for the two keys, planner on/off/undo and idempotent replan, the failed
  check rolling back, the draft round trip, and a Customise screenshot.
