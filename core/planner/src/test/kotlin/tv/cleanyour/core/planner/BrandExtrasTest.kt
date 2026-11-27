package tv.cleanyour.core.planner

import tv.cleanyour.core.model.EnabledState
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.PackageState
import tv.cleanyour.core.probe.PhoneRoles
import tv.cleanyour.core.spec.BundledPhoneExtras
import tv.cleanyour.core.spec.ExtraGroup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Bloatless 1.2.0 (brand extras): what is listed, ticked, blocked and refused.
class BrandExtrasTest {
    private val own = PackageName("com.ajim.bloatless")
    private val sms = PackageName("com.vendor.sms")
    private val roles = PhoneRoles(null, sms, null, null, null)
    private val catalog = BundledPhoneExtras.parse("""
        # uad-ng abc1234 schema 1
        com.ads.one	R	ADS	Ads One		shows ads
        com.brand.adv	A	BRAND	Brand Adv		some use it
        com.brand.x	R	BRAND	X	com.brand.y	needed by Y
        com.brand.y	R	BRAND	Y		needs X
        com.vendor.sms	R	BRAND	Vendor SMS		sms app
        com.android.settings	R	AOSP	Settings		settings
        com.ajim.bloatless	R	PARTNER	Bloatless		itself
        com.android.packageinstaller	R	AOSP	Installer		installs
        com.brand.off	R	BRAND	Off		already off
        com.partner.p	R	PARTNER	Partner		a game stub
    """.trimIndent() + "\n")
    private fun p(s: String) = PackageName(s)
    private fun state(enabled: Boolean) = PackageState(if (enabled) EnabledState.ENABLED else EnabledState.DISABLED_USER, true, 1, null, false, false, null, false)
    private fun pkgs(vararg on: String, off: List<String> = emptyList()) = on.associate { p(it) to state(true) } + off.associate { p(it) to state(false) }
    private fun view(packages: Map<PackageName, PackageState>, ticks: Set<PackageName> = emptySet(), r: PhoneRoles = roles) =
        BrandExtras.view(catalog, packages, r, self = false, ownPkg = own, ticks = ticks)
    private fun pkgsOf(sections: List<ExtraSection>) = sections.flatMap { s -> s.rows.map { it.entry.pkg } }.toSet()

    @Test fun recommendedInMainAdvancedInMore() {
        val v = view(pkgs("com.ads.one", "com.brand.adv"))
        assertEquals(setOf(p("com.ads.one")), pkgsOf(v.main))
        assertEquals(setOf(p("com.brand.adv")), pkgsOf(v.more))
        assertEquals(setOf(p("com.ads.one")), BrandExtras.defaultTicks(v))
    }

    @Test fun onlyPresentPackages() {
        val v = view(pkgs("com.ads.one"))
        assertTrue(p("com.brand.adv") !in v.listed)
        assertTrue(v.switchedOff.none { it.pkg == p("com.brand.adv") })
    }

    @Test fun disabledGoToSwitchedOff() {
        val v = view(pkgs("com.ads.one", off = listOf("com.brand.off")))
        assertEquals(listOf(p("com.brand.off")), v.switchedOff.map { it.pkg })
        assertTrue(p("com.brand.off") !in v.listed)
    }

    @Test fun roleHoldersAreNeverListed() {
        val all = pkgs("com.vendor.sms", "com.ads.one")
        assertTrue(sms !in view(all).listed)
        assertEquals("used by the phone", BrandExtras.refusal(sms, catalog, all, roles, false, own))
    }

    @Test fun connectionAndSelfAndDenylist() {
        val all = pkgs("com.android.settings", "com.ajim.bloatless", "com.android.packageinstaller")
        assertEquals("keeps this phone's connection to Bloatless", BrandExtras.refusal(p("com.android.settings"), catalog, all, roles, false, own))
        assertEquals("this is Bloatless itself", BrandExtras.refusal(own, catalog, all, roles, false, own))
        assertTrue(BrandExtras.refusal(p("com.android.packageinstaller"), catalog, all, roles, false, own)!!.startsWith("protected: "))
        assertTrue(view(all).listed.isEmpty())
        assertEquals("not in the brand extras list", BrandExtras.refusal(p("com.not.listed"), catalog, all + pkgs("com.not.listed"), roles, false, own))
        assertEquals("not on this phone", BrandExtras.refusal(p("com.ads.one"), catalog, all, roles, false, own))
    }

    @Test fun unknownRolesListNothing() {
        val v = view(pkgs("com.ads.one", off = listOf("com.brand.off")), r = roles.copy(known = false))
        assertTrue(v.listed.isEmpty())
        assertTrue(v.switchedOff.isEmpty())
        assertEquals("couldn't read which apps the phone relies on (keyboard, SMS): try again",
            BrandExtras.refusal(p("com.ads.one"), catalog, pkgs("com.ads.one"), roles.copy(known = false), false, own))
    }

    @Test fun neededByFollowsTheTicks() {
        val all = pkgs("com.brand.x", "com.brand.y")
        val x = catalog.entries.getValue(p("com.brand.x"))
        val loose = view(all)
        assertEquals(p("com.brand.y"), loose.more.flatMap { it.rows }.single { it.entry.pkg == p("com.brand.x") }.neededBy)
        assertTrue(p("com.brand.x") !in BrandExtras.defaultTicks(loose))
        val both = view(all, ticks = setOf(p("com.brand.x"), p("com.brand.y")))
        assertNull(both.main.flatMap { it.rows }.single { it.entry.pkg == p("com.brand.x") }.neededBy)
        assertEquals(p("com.brand.y"), BrandExtras.blockedBy(x, all, setOf(p("com.brand.x"))))
        assertNull(BrandExtras.blockedBy(x, pkgs("com.brand.x"), setOf(p("com.brand.x"))), "Y not installed")
        assertNull(BrandExtras.blockedBy(x, pkgs("com.brand.x", off = listOf("com.brand.y")), setOf(p("com.brand.x"))), "Y already off")
    }

    // Final review 1: the engine refuses persistent packages and home screens; the screen must not list them.
    @Test fun theEngineRulesApply() {
        val persistent = pkgs("com.ads.one", "com.brand.y") + (p("com.ads.one") to state(true).copy(persistent = true))
        val snap = tv.cleanyour.testing.fixtures.Samples.snapshot(packages = persistent)
        val v = BrandExtras.view(catalog, persistent, roles, false, own, emptySet(), snap)
        assertTrue(p("com.ads.one") !in v.listed, "persistent")
        assertTrue(p("com.brand.y") in v.listed)
        assertTrue(BrandExtras.offRefusal(p("com.ads.one"), catalog, persistent, roles, false, own, snap) != null)
    }

    // 1.3.0 (field test: a bokeh camera and a screen recorder were ticked): only junk is ticked by
    // default (Ads and tracking, Partner apps), and never an app the person used in the last 30 days.
    @Test fun onlyJunkIsTickedByDefault() {
        val v = view(pkgs("com.ads.one", "com.brand.y", "com.partner.p"))
        assertEquals(setOf(p("com.ads.one"), p("com.partner.p")), BrandExtras.defaultTicks(v))
        assertTrue(p("com.brand.y") in pkgsOf(v.main), "brand apps are listed, just not ticked")
    }

    @Test fun anAppInUseIsNeverTickedByDefault() {
        val all = pkgs("com.ads.one", "com.partner.p")
        val v = BrandExtras.view(catalog, all, roles, false, own, emptySet(), used = setOf(p("com.partner.p")))
        assertEquals(setOf(p("com.ads.one")), BrandExtras.defaultTicks(v))
        assertTrue(v.main.flatMap { it.rows }.single { it.entry.pkg == p("com.partner.p") }.used)
    }

    @Test fun emptyViewHasNoGroups() {
        val v = view(pkgs("com.unrelated.app"))
        assertEquals(emptyList(), v.main)
        assertEquals(emptyList(), v.more)
    }

    @Test fun sectionsInGroupOrder() {
        val v = view(pkgs("com.brand.y", "com.ads.one"))
        assertEquals(listOf(ExtraGroup.ADS, ExtraGroup.BRAND), v.main.map { it.group })
    }
}
