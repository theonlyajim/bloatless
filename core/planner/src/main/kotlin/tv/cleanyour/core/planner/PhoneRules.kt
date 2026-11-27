package tv.cleanyour.core.planner

import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.ops.Denylist
import tv.cleanyour.core.probe.PhoneApp
import tv.cleanyour.core.probe.PhoneRoles

// Bloatless 1.1.0 (phones): what a phone action may touch. Phase 1 acts on user apps only (a system app
// waits for phase 3's tested brand lists), never on what the phone relies on (keyboard, SMS, dialer,
// launcher, assistant), never on Bloatless, and a phone cleaning itself never touches what keeps its
// Wireless debugging connection (Settings, the shell). A preload may be switched off, not removed.
// The install-permission switch is only an app-op, so it may name system apps (a browser) too.
enum class PhoneVerb { SWITCH_OFF, SWITCH_ON, REMOVE, STOP_DRAWING, ALLOW_DRAWING, MUTE, UNMUTE, BLOCK_SIDELOAD, ALLOW_SIDELOAD }

object PhoneRules {
    val CONNECTION = setOf("com.android.settings", "com.android.shell", "com.android.systemui", "com.android.adbd", "com.google.android.gms", "android")
    val ANY_APP = setOf(PhoneVerb.BLOCK_SIDELOAD, PhoneVerb.ALLOW_SIDELOAD)
    private val RISKY = setOf(PhoneVerb.SWITCH_OFF, PhoneVerb.REMOVE, PhoneVerb.MUTE)

    fun refusal(pkg: PackageName, app: PhoneApp?, verb: PhoneVerb, roles: PhoneRoles, self: Boolean, ownPkg: PackageName): String? {
        if (pkg == ownPkg) return "this is Bloatless itself"
        if (self && pkg.value in CONNECTION) return "keeps this phone's connection to Bloatless"
        Denylist.staticReason(pkg.value)?.let { return "protected: $it" }
        if (pkg in listOfNotNull(roles.keyboard, roles.sms, roles.dialer, roles.launcher, roles.assistant)) return "used by the phone"
        if (!roles.known && verb in RISKY) return "couldn't read which apps the phone relies on (keyboard, SMS): try again"
        if (app == null && verb !in ANY_APP) return "a system app (not changed in this version)"
        if (verb == PhoneVerb.REMOVE && app?.preload == true) return "came with the phone: switch it off instead"
        return null
    }
}
