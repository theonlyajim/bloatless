package tv.cleanyour.core.probe

import tv.cleanyour.core.model.PackageName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Bloatless 1.1.0: the phone reads, parsed from what Android prints. emulator-35 is the Android 15
// emulator's own output; adware-scene is the same formats with a game drawing over WhatsApp.
class PhoneParsersTest {
    private fun res(scene: String, name: String) = javaClass.getResource("/phone/$scene/$name.txt")!!.readText()
    private fun pkg(s: String) = PackageName(s)

    private fun scene(name: String) = PhoneParsers.apps(
        packages = res(name, "packages"), launcher = res(name, "launcher"), appops = res(name, "appops"),
        details = res(name, "details"), firstBoot = runCatching { res(name, "firstboot") }.getOrDefault(""), tz = runCatching { res(name, "tz") }.getOrDefault("+0000"),
    )

    @Test fun userAppsAreTheThirdPartyListWithTheirInstaller() {
        val apps = scene("emulator-35")
        assertEquals(setOf(pkg("com.ajim.bloatless"), pkg("com.gathin.tvhome")), apps.map { it.pkg }.toSet())
        assertNull(apps.first { it.pkg == pkg("com.gathin.tvhome") }.installer, "installer=null is no installer")
        val adware = scene("adware-scene")
        assertEquals("com.android.vending", adware.first { it.pkg == pkg("com.whatsapp") }.installer)
        assertEquals("com.android.chrome", adware.first { it.pkg == pkg("com.super.cleaner.pro") }.installer)
    }

    @Test fun aPreloadIsKnownByInstallerAndFirstBoot() {
        val apps = scene("adware-scene").associateBy { it.pkg.value }
        assertTrue(apps.getValue("com.facebook.katana").preload, "no installer, installed within a day of first boot")
        assertFalse(apps.getValue("com.whatsapp").preload)
        assertFalse(apps.getValue("com.puzzle.jewel.block").preload)
    }

    @Test fun hiddenIconsAreFound() {
        val apps = scene("adware-scene").associateBy { it.pkg.value }
        assertFalse(apps.getValue("com.puzzle.jewel.block").launcherVisible)
        assertTrue(apps.getValue("com.whatsapp").launcherVisible)
        assertTrue(apps.getValue("com.super.cleaner.pro").launcherVisible, "a short .MainActivity component counts")
    }

    @Test fun drawsOverAndInstallPermissionReadAppops() {
        val apps = scene("adware-scene").associateBy { it.pkg.value }
        assertTrue(apps.getValue("com.puzzle.jewel.block").drawsOver)
        assertFalse(apps.getValue("com.whatsapp").drawsOver)
        assertTrue(apps.getValue("com.whatsapp").canInstallApps)
        assertFalse(apps.getValue("com.puzzle.jewel.block").notificationsMuted)
        assertTrue(scene("emulator-35").first { it.pkg.value == "com.gathin.tvhome" }.drawsOver)
    }

    @Test fun enabledAndInstallTimesAreRead() {
        val apps = scene("adware-scene").associateBy { it.pkg.value }
        assertFalse(apps.getValue("com.facebook.katana").enabled, "enabled=3 is switched off by the user")
        assertTrue(apps.getValue("com.super.cleaner.pro").enabled)
        // 2026-11-24 20:15:00 at +08:00
        assertEquals(java.time.OffsetDateTime.parse("2026-11-24T20:15:00+08:00").toInstant().toEpochMilli(), apps.getValue("com.puzzle.jewel.block").firstInstallMs)
    }

    // The whole APPS script as the Android 15 emulator printed it: the nested "-- " sections reach the parser.
    @Test fun theRealScriptOutputParses() {
        val apps = AdbPhoneProbe().parseApps(res("emulator-35", "apps-script")).associateBy { it.pkg.value }
        assertEquals(setOf("com.ajim.bloatless", "com.gathin.tvhome"), apps.keys)
        assertTrue(apps.getValue("com.gathin.tvhome").drawsOver, "the APPOPS section reached the parser")
        assertTrue(apps.getValue("com.gathin.tvhome").firstInstallMs != null, "the DETAILS section reached the parser")
    }

    // The script the probe sends is the one that produced the fixture.
    @Test fun theScriptIsTheOneTheFixtureCameFrom() {
        val s = AdbPhoneProbe.APPS.text
        assertTrue("echo \"-- \$o\"; appops query-op --user 0 \$o; done;" in s)
        assertTrue("sed" !in s)
    }

    @Test fun rolesAreReadPerAndroidVersion() {
        val r = PhoneParsers.roles(res("adware-scene", "roles"))
        assertEquals(pkg("com.google.android.apps.messaging"), r.sms)
        assertEquals(pkg("com.miui.home"), r.launcher)
        assertNull(r.assistant, "no holder")
        assertEquals(pkg("com.swiftkey.keyboard"), r.keyboard, "from the IME component")
        assertEquals(pkg("com.google.android.dialer"), PhoneParsers.roles(res("emulator-35", "roles")).dialer)
    }

    @Test fun recentlyInFrontIsNewestFirstWithWhatItCoveredAndOverlays() {
        val f = PhoneParsers.inFront(res("adware-scene", "events"), res("adware-scene", "windows"), tz = "+0800", nowMs = java.time.OffsetDateTime.parse("2026-11-27T10:45:00+08:00").toInstant().toEpochMilli())
        assertEquals(pkg("com.puzzle.jewel.block"), f.first().pkg, "the overlay on screen now comes first")
        assertTrue(f.first().overlay)
        val resumed = f.filterNot { it.overlay }
        assertEquals(listOf("com.puzzle.jewel.block", "com.whatsapp", "com.super.cleaner.pro"), resumed.map { it.pkg.value })
        assertEquals(pkg("com.whatsapp"), resumed.first().over, "it came up over WhatsApp")
        assertFalse(f.any { it.overlay && it.pkg.value == "com.super.cleaner.pro" }, "an overlay window that is hidden (0x8) is not counted")
        assertFalse(f.any { it.pkg.value == "com.android.systemui" })
    }
}
