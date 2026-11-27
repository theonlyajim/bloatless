# Brand extras: smarter ticks, and QR pairing (Bloatless 1.3.0)

Date: 2026-11-27. Approved by Ajim in chat ("1 setuju, 2 setuju, build dulu").

## Why

A friend tested 1.2.0: Brand extras ticked too many apps people use (a bokeh camera, a screen
recorder), because every UAD "Recommended" entry was ticked. The aim is to switch off junk the phone
does not use (ad services, preinstalled games and stubs), not the brand's features. The same tester
found 6-digit pairing tedious.

## Decisions

1. **Never tick an app the person uses.** The phone's usage stats (`dumpsys usagestats`,
   `lastTimeUsed`/`lastTimeVisible`) give each package's last use; one used in the last 30 days is
   never ticked by default and its row says "You use this". It can still be ticked by hand.
2. **Tick only clear junk by default:** UAD Recommended entries in the **Ads and tracking** and
   **Partner apps** groups, not used in 30 days.
3. **Brand apps, Google extras, Carrier apps and Android extras are listed but not ticked** by
   default; the person ticks what they want.
4. **QR pairing for "Another phone":** Bloatless shows a QR code (`WIFI:T:ADB;S:<name>;P:<password>;;`,
   the format Android's "Pair device with QR code" reads); the other phone scans it; Bloatless finds
   that phone's pairing service by the name and pairs with the password. The 6-digit way stays.
5. **This phone keeps the notification code**, with clearer steps and an "Open Wireless debugging"
   button that tries Settings' Wireless debugging page and falls back to Developer options.
6. Not done: Bloatless switching Wireless debugging on by itself (WRITE_SECURE_SETTINGS); the app's
   rule that it never turns debugging on stays.

## Safety

All phase 1 and phase 3 rules stay (roles, connection, denylist, SwitchOffRule, neededBy, careful.tsv).
Unreadable usage stats count as "unknown": then nothing outside Ads and tracking is ticked either way,
and the page works as before minus the "You use this" labels.
