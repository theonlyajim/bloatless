package tv.cleanyour.core.probe

import tv.cleanyour.core.model.PACKAGE_RE
import tv.cleanyour.core.model.PackageName
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

// Bloatless 1.1.0 (phones): parsers for what Android 11+ prints for the phone reads (fixtures under
// core/probe/src/test/resources/phone). Pure: AdbPhoneProbe runs the lines, these read the output.
object PhoneParsers {
    private val UID_LINE = Regex("^  Uid u(\\d+)a(\\d+):")
    private val MUTED_MODE = Regex("POST_NOTIFICATION: mode=(ignore|deny)")
    private val UID = Regex("\\buid:(\\d+)")
    private val PACKAGE_LINE = Regex("^package:(\\S+)=([A-Za-z][A-Za-z0-9_.]*)\\s+installer=(\\S+)")
    private val TIME = Regex("firstInstallTime=(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})")
    private val ENABLED = Regex("\\benabled=(\\d)")
    private val EVENT = Regex("time=\"(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})\" type=(ACTIVITY_RESUMED|MOVE_TO_FOREGROUND) package=(\\S+)")
    private val USAGE_PKG = Regex(" package=(\\S+) totalTimeUsed=")
    private val USAGE_TIME = Regex("lastTime(?:Used|Visible)=\"(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})\"")
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private const val DAY_MS = 86_400_000L

    fun offset(tz: String): ZoneOffset = runCatching { ZoneOffset.of(tz.trim().let { if (it.length == 5) it.substring(0, 3) + ":" + it.substring(3) else it }) }.getOrDefault(ZoneOffset.UTC)

    // "package=com.x totalTimeUsed=… lastTimeUsed="2026-11-26 11:32:33" … lastTimeVisible="…"": the newest
    // of both, over every line of a package; the 1970 placeholder (never) is no use.
    fun lastUsed(usage: String, tz: String): Map<PackageName, Long> {
        val zone = tz.trim().ifBlank { "+0000" }
        val out = HashMap<PackageName, Long>()
        for (line in usage.lines()) {
            val pkg = pkgOrNull(USAGE_PKG.find(line)?.groupValues?.get(1)) ?: continue
            val t = USAGE_TIME.findAll(line).mapNotNull { m -> m.groupValues[1].takeUnless { it.startsWith("1970-") }?.let { stampMs(it, zone) } }.maxOrNull() ?: continue
            if (t > (out[pkg] ?: Long.MIN_VALUE)) out[pkg] = t
        }
        return out
    }

    fun stampMs(s: String, tz: String): Long? = runCatching { LocalDateTime.parse(s, STAMP).toInstant(offset(tz)).toEpochMilli() }.getOrNull()

    private fun pkgOrNull(s: String?): PackageName? = s?.trim()?.takeIf { PACKAGE_RE.matches(it) }?.let { PackageName(it) }

    // "== NAME" sections, in order.
    fun sections(text: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>(); var cur: MutableList<String>? = null
        for (line in text.lines()) {
            if (line.startsWith("== ")) { cur = mutableListOf<String>().also { out[line.removePrefix("== ").trim()] = it } } else cur?.add(line)
        }
        return out
    }

    // `notify`: `dumpsys appops --op POST_NOTIFICATION` cut to its "  Uid u0a166:" and "POST_NOTIFICATION: mode=…" lines.
    fun mutedUids(notify: String): Set<Int> {
        val out = HashSet<Int>(); var uid: Int? = null
        for (l in notify.lines()) {
            if (l.startsWith("  Uid ")) { uid = UID_LINE.find(l)?.let { m -> m.groupValues[1].toInt() * 100_000 + 10_000 + m.groupValues[2].toInt() }; continue }
            if (MUTED_MODE.containsMatchIn(l)) uid?.let { out += it }
        }
        return out
    }

    fun apps(packages: String, launcher: String, appops: String, details: String, firstBoot: String, tz: String, notify: String = ""): List<PhoneApp> {
        val mutedUids = mutedUids(notify)
        val uidOf = packages.lines().mapNotNull { l -> PACKAGE_LINE.find(l.trim())?.let { m -> m.groupValues[2] to UID.find(l)?.groupValues?.get(1)?.toIntOrNull() } }.toMap()
        val visible = launcher.lines().map { it.trim() }.filter { '/' in it && ' ' !in it }.mapNotNull { pkgOrNull(it.substringBefore('/')) }.toSet()
        val ops = sections(appops).mapValues { (_, lines) -> lines.mapNotNull { pkgOrNull(it) }.toSet() }
        fun op(prefix: String) = ops.entries.firstOrNull { it.key.startsWith(prefix) }?.value.orEmpty()
        val drawsOver = op("SYSTEM_ALERT_WINDOW"); val installs = op("REQUEST_INSTALL_PACKAGES"); val muted = op("POST_NOTIFICATION")
        val detail = sections(details)
        val boot = TIME.find(firstBoot)?.groupValues?.get(1)?.let { stampMs(it, tz) }
        return packages.lines().mapNotNull { PACKAGE_LINE.find(it.trim()) }.mapNotNull { m ->
            val pkg = pkgOrNull(m.groupValues[2]) ?: return@mapNotNull null
            val installer = m.groupValues[3].takeIf { it != "null" }
            val d = detail[pkg.value].orEmpty().joinToString("\n")
            val first = TIME.find(d)?.groupValues?.get(1)?.let { stampMs(it, tz) }
            val enabledCode = d.lines().firstOrNull { it.trim().startsWith("User 0:") }?.let { ENABLED.find(it)?.groupValues?.get(1)?.toInt() } ?: 0
            PhoneApp(
                pkg = pkg, label = null, installer = installer, firstInstallMs = first,
                launcherVisible = pkg in visible, drawsOver = pkg in drawsOver, canInstallApps = pkg in installs,
                preload = installer == null && first != null && boot != null && first - boot in 0..DAY_MS,
                enabled = enabledCode <= 1, notificationsMuted = pkg in muted || uidOf[pkg.value]?.let { u -> u in mutedUids } == true,
            )
        }
    }

    fun roles(text: String): PhoneRoles {
        val s = sections(text)
        fun holder(k: String) = s[k].orEmpty().firstNotNullOfOrNull { pkgOrNull(it) }
        val ime = s["IME"].orEmpty().firstOrNull { '/' in it }?.substringBefore('/')
        return PhoneRoles(keyboard = pkgOrNull(ime), sms = holder("SMS"), dialer = holder("DIALER"), launcher = holder("HOME"), assistant = holder("ASSISTANT"))
    }

    // Newest first: overlay windows on screen now (shown, APPLICATION_OVERLAY), then the resumed apps,
    // each with the app that was in front just before it.
    fun inFront(events: String, windows: String, tz: String, nowMs: Long): List<InFront> {
        val resumed = events.lines().mapNotNull { EVENT.find(it) }.mapNotNull { m ->
            val at = stampMs(m.groupValues[1], tz) ?: return@mapNotNull null
            pkgOrNull(m.groupValues[3])?.let { it to at }
        }.sortedBy { it.second }
        val withOver = resumed.mapIndexed { i, (p, at) -> InFront(p, at, resumed.getOrNull(i - 1)?.first?.takeIf { it != p }, overlay = false) }.reversed()
        val overlays = windows.split(Regex("(?m)^\\s*Window #")).drop(1).mapNotNull { block ->
            if ("ty=APPLICATION_OVERLAY" !in block || !Regex("mViewVisibility=0x0\\b").containsMatchIn(block)) return@mapNotNull null
            pkgOrNull(Regex("package=(\\S+)").find(block)?.groupValues?.get(1))
        }.distinct().map { p -> InFront(p, nowMs, withOver.firstOrNull { it.pkg != p }?.pkg, overlay = true) }
        return overlays + withOver
    }
}
