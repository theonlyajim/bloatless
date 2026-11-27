package tv.cleanyour.core.spec

import tv.cleanyour.core.model.PackageName

// Bloatless 1.2.0 (brand extras on phones): UAD-ng's list (GPL-3.0-or-later), converted by
// tools/bloatless-extras/make.py into phone-extras.tsv. Only Recommended and Advanced entries are
// bundled; Expert and Unsafe never reach the app.
enum class ExtraTier { RECOMMENDED, ADVANCED }
enum class ExtraGroup { ADS, BRAND, PARTNER, GOOGLE, CARRIER, AOSP }

data class ExtraEntry(val pkg: PackageName, val tier: ExtraTier, val group: ExtraGroup, val name: String,
    val neededBy: List<PackageName>, val description: String)

data class PhoneExtrasCatalog(val uadCommit: String, val entries: Map<PackageName, ExtraEntry>)

object BundledPhoneExtras {
    const val RESOURCE = "/tv/cleanyour/core/spec/phone-extras.tsv"
    private val HEADER = Regex("^# uad-ng ([0-9a-f]{7,40}) schema 1$")

    fun parse(text: String): PhoneExtrasCatalog {
        val lines = text.lines()
        val commit = HEADER.find(lines.firstOrNull().orEmpty())?.groupValues?.get(1)
        require(commit != null) { "phone-extras.tsv: missing \"# uad-ng <commit> schema 1\" header" }
        val out = LinkedHashMap<PackageName, ExtraEntry>()
        lines.drop(1).forEachIndexed { i, line ->
            if (line.isBlank()) return@forEachIndexed
            val f = line.split('\t')
            val at = "phone-extras.tsv:${i + 2}"
            require(f.size == 6) { "$at: expected 6 fields, got ${f.size}" }
            val tier = when (f[1]) { "R" -> ExtraTier.RECOMMENDED; "A" -> ExtraTier.ADVANCED; else -> throw IllegalArgumentException("$at: tier ${f[1]}") }
            val group = runCatching { ExtraGroup.valueOf(f[2]) }.getOrElse { throw IllegalArgumentException("$at: group ${f[2]}") }
            val pkg = PackageName(f[0])
            val needed = f[4].split(',').filter { it.isNotBlank() }.map { PackageName(it) }
            require(out.put(pkg, ExtraEntry(pkg, tier, group, f[3], needed, f[5])) == null) { "$at: ${f[0]} listed twice" }
        }
        return PhoneExtrasCatalog(commit, out)
    }

    val bundled: PhoneExtrasCatalog by lazy {
        val bytes = BundledPhoneExtras::class.java.getResourceAsStream(RESOURCE)?.use { it.readBytes() }
            ?: error("phone-extras.tsv missing from the :core:spec resources")
        parse(bytes.decodeToString())
    }
}
