package tv.cleanyour.core.planner

import tv.cleanyour.core.model.SettingKey

// Bloatless 1.0.9 (Block ads): AdGuard DNS as the TV's Private DNS (Android 9 and later).
// HOST is kept as data so a Family option or a custom host later is a small change.
object BlockAdsSpec {
    const val HOST = "dns.adguard-dns.com"
    const val PROBE_HOST = "connectivitycheck.gstatic.com"   // the name the check resolves on the TV
    const val MIN_SDK = 28

    fun isOn(settings: Map<SettingKey, String?>): Boolean =
        settings[SettingKey.PRIVATE_DNS_MODE] == "hostname" && settings[SettingKey.PRIVATE_DNS_SPECIFIER] == HOST
}
