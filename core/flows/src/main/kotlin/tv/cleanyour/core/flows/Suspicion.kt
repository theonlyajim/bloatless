package tv.cleanyour.core.flows

import tv.cleanyour.core.probe.PhoneApp
import tv.cleanyour.core.probe.PhoneRoles

// Bloatless 1.1.0 (phones): why a user app looks like the source of pop-up ads. Only a read; nothing is
// changed without a tap. An app the phone relies on is listed with "used by the phone" and no actions.
enum class Reason { DRAWS_OVER, HIDDEN_ICON, NEW, OUTSIDE_PLAY }

data class Suspect(val app: PhoneApp, val reasons: Set<Reason>, val usedByPhone: Boolean)

object Suspicion {
    const val NEW_DAYS = 14L
    private val STORES = setOf("com.android.vending", "com.sec.android.app.samsungapps", "com.xiaomi.market", "com.heytap.market", "com.oppo.market", "com.huawei.appmarket", "com.bbk.appstore")

    fun of(apps: List<PhoneApp>, roles: PhoneRoles, nowMs: Long): List<Suspect> {
        val used = listOfNotNull(roles.keyboard, roles.sms, roles.dialer, roles.launcher, roles.assistant).toSet()
        return apps.mapNotNull { a ->
            val r = buildSet {
                if (a.drawsOver) add(Reason.DRAWS_OVER)
                if (!a.launcherVisible) add(Reason.HIDDEN_ICON)
                a.firstInstallMs?.let { first -> if (nowMs - first in 0..NEW_DAYS * 86_400_000L) add(Reason.NEW) }
                if (!a.preload && a.installer != null && a.installer !in STORES) add(Reason.OUTSIDE_PLAY)
            }
            if (r.isEmpty()) null else Suspect(a, r, a.pkg in used)
        }.sortedWith(compareByDescending<Suspect> { it.reasons.size }.thenBy { it.usedByPhone })
    }
}
