package tv.cleanyour.core.planner

import tv.cleanyour.core.model.EnabledState
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.PackageState
import tv.cleanyour.core.model.Snapshot
import tv.cleanyour.core.ops.Denylist
import tv.cleanyour.core.probe.PhoneRoles
import tv.cleanyour.core.spec.ExtraEntry
import tv.cleanyour.core.spec.ExtraGroup
import tv.cleanyour.core.spec.ExtraTier
import tv.cleanyour.core.spec.PhoneExtrasCatalog

// Bloatless 1.2.0 (brand extras on phones): which of UAD-ng's packages a phone lists, ticks and may
// switch off or on. Pure: the screen (PhoneManageMachine) and the planner ask the same rules, so
// nothing is offered that the planner would refuse. The phase 1 rules beat UAD: role holders, the
// connection packages, the static denylist and Bloatless itself are never listed.
// neededBy: blocked by this enabled app; used: the person used it in the last 30 days (never ticked by default).
data class ExtraRow(val entry: ExtraEntry, val neededBy: PackageName? = null, val used: Boolean = false)
data class ExtraSection(val group: ExtraGroup, val rows: List<ExtraRow>)
data class ExtrasView(val main: List<ExtraSection>, val more: List<ExtraSection>, val switchedOff: List<ExtraEntry>) {
    val listed: Set<PackageName> get() = (main + more).flatMap { s -> s.rows.map { it.entry.pkg } }.toSet()
}

object BrandExtras {
    // `snapshot`: the phone's read, so the engine's switch-off rule (persistent, keyboard, home screens) is asked too.
    fun view(catalog: PhoneExtrasCatalog, packages: Map<PackageName, PackageState>, roles: PhoneRoles, self: Boolean, ownPkg: PackageName,
             ticks: Set<PackageName>, snapshot: Snapshot? = null, used: Set<PackageName> = emptySet()): ExtrasView {
        if (!roles.known) return ExtrasView(emptyList(), emptyList(), emptyList())
        val ok = catalog.entries.values.filter { refusal(it.pkg, catalog, packages, roles, self, ownPkg) == null }
        val (on0, off) = ok.partition { isOn(packages.getValue(it.pkg)) }
        val on = on0.filter { offRefusal(it.pkg, catalog, packages, roles, self, ownPkg, snapshot) == null }
        val rows = on.map { ExtraRow(it, blockedBy(it, packages, ticks), it.pkg in used) }
        val main = rows.filter { it.entry.tier == ExtraTier.RECOMMENDED && it.neededBy == null }
        val more = rows - main.toSet()
        return ExtrasView(sections(main), sections(more), off.sortedBy { it.name.lowercase() })
    }

    // 1.3.0 (field test): only clear junk is ticked by default, Ads and tracking and Partner apps (preinstalled
    // games and stubs), and never an app the person uses; brand, Google, carrier and Android extras are the person's call.
    val JUNK = setOf(ExtraGroup.ADS, ExtraGroup.PARTNER)

    fun defaultTicks(view: ExtrasView): Set<PackageName> = view.main.flatMap { s ->
        s.rows.filter { it.entry.tier == ExtraTier.RECOMMENDED && it.neededBy == null && !it.used && it.entry.group in JUNK }.map { it.entry.pkg }
    }.toSet()

    // The window the screen counts as "you use this".
    const val USED_WINDOW_MS = 30L * 24 * 60 * 60 * 1000

    fun blockedBy(entry: ExtraEntry, packages: Map<PackageName, PackageState>, plan: Set<PackageName>): PackageName? =
        entry.neededBy.firstOrNull { n -> n !in plan && packages[n]?.let(::isOn) == true }

    fun refusal(pkg: PackageName, catalog: PhoneExtrasCatalog, packages: Map<PackageName, PackageState>, roles: PhoneRoles, self: Boolean, ownPkg: PackageName): String? {
        if (pkg == ownPkg) return "this is Bloatless itself"
        // Unlike PhoneRules (self only), always: another phone's Settings or Play services are not brand extras either.
        if (pkg.value in PhoneRules.CONNECTION) return "keeps this phone's connection to Bloatless"
        Denylist.staticReason(pkg.value)?.let { return "protected: $it" }
        if (!roles.known) return "couldn't read which apps the phone relies on (keyboard, SMS): try again"
        if (pkg in listOfNotNull(roles.keyboard, roles.sms, roles.dialer, roles.launcher, roles.assistant)) return "used by the phone"
        if (pkg !in catalog.entries) return "not in the brand extras list"
        if (pkg !in packages) return "not on this phone"
        return null
    }

    // Switching off: refusal, then the rule the engine applies to every switch-off (SwitchOffRule), so
    // nothing is listed or planned that the engine would refuse (final review 1).
    fun offRefusal(pkg: PackageName, catalog: PhoneExtrasCatalog, packages: Map<PackageName, PackageState>, roles: PhoneRoles, self: Boolean,
                   ownPkg: PackageName, snapshot: Snapshot?): String? =
        refusal(pkg, catalog, packages, roles, self, ownPkg) ?: SwitchOffRule.reason(pkg, packages[pkg], null, snapshot, emptyList())?.let { "protected: $it" }

    // The ticks with every blocked one taken out, again until none is (one untick can block another).
    fun settle(catalog: PhoneExtrasCatalog, packages: Map<PackageName, PackageState>, ticks: Set<PackageName>): Set<PackageName> {
        var t = ticks
        while (true) {
            val next = t.filter { p -> catalog.entries[p]?.let { blockedBy(it, packages, t) } == null }.toSet()
            if (next == t) return t
            t = next
        }
    }

    fun isOn(s: PackageState): Boolean = s.enabled == EnabledState.ENABLED || s.enabled == EnabledState.DEFAULT

    private fun sections(rows: List<ExtraRow>): List<ExtraSection> =
        rows.groupBy { it.entry.group }.toSortedMap().map { (g, r) -> ExtraSection(g, r.sortedBy { it.entry.name.lowercase() }) }
}
