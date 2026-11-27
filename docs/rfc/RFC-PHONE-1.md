# RFC-PHONE-1: phones and tablets in the frozen model

Bloatless 1.1.0 cleans phones and tablets as well as TVs (design:
`docs/superpowers/specs/2026-11-27-phones-and-tablets-design.md`, approved by Ajim, which is this
RFC's sign-off for the Bloatless fork). It changes the frozen interfaces in four places and nowhere
else: `Model.kt` gains `enum class DeviceKind { TV, PHONE, TABLET }` and `Tv.kind` (default TV, so
every stored record and old JSON reads as a TV); `Ops.kt` gains `Op.SetAppOp(pkg, appOp, mode)`
with `enum class AppOpMode { ALLOW, IGNORE, DENY, DEFAULT }` (its prior is the previous mode, its
inverse sets that mode back), `Op.RemoveUserApp(pkg)` (`pm uninstall --user 0`, no inverse), and
two more `AppOpName` values, POST_NOTIFICATION and REQUEST_INSTALL_PACKAGES. The TV ops
(`AppOpAllow` for the bundled launcher only, `Uninstall` for our own apps) are unchanged, and the
planner, not the renderer, keeps phone actions to user apps.
