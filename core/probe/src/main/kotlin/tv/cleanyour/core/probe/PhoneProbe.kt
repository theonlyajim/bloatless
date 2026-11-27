package tv.cleanyour.core.probe

import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.RawShell
import tv.cleanyour.core.model.ShellLine
import tv.cleanyour.core.session.ExecSpec
import tv.cleanyour.core.session.RetryClass
import tv.cleanyour.core.session.TvSession

// Bloatless 1.1.0 (phones): one user app as the phone reads it.
data class PhoneApp(val pkg: PackageName, val label: String?, val installer: String?, val firstInstallMs: Long?, val launcherVisible: Boolean,
    val drawsOver: Boolean, val canInstallApps: Boolean, val preload: Boolean, val enabled: Boolean, val notificationsMuted: Boolean)

// The apps the phone itself relies on; never acted on.
// `known` false: the read failed, so any app might be one of them (PhoneRules then refuses the risky verbs).
data class PhoneRoles(val keyboard: PackageName?, val sms: PackageName?, val dialer: PackageName?, val launcher: PackageName?, val assistant: PackageName?, val known: Boolean = true)

// An app that was in front (resumed) or is drawing over the screen (overlay), and what it came up over.
data class InFront(val pkg: PackageName, val atMs: Long, val over: PackageName?, val overlay: Boolean)

interface PhoneProbe {
    suspend fun apps(s: TvSession): List<PhoneApp>
    suspend fun roles(s: TvSession): PhoneRoles
    suspend fun recentlyInFront(s: TvSession, sinceMs: Long, nowMs: Long): List<InFront>
    // Every app (system ones too) that may install other apps (REQUEST_INSTALL_PACKAGES allowed).
    suspend fun sideloaders(s: TvSession): List<PackageName>
    // Bloatless 1.3.0: when each app was last used or on screen (epoch ms); an app never used is absent.
    // Empty when the read fails: nothing then counts as used.
    suspend fun lastUsed(s: TvSession): Map<PackageName, Long> = emptyMap()
}

// Fixed read-only scripts (no data in them); each section starts with "== NAME".
@OptIn(RawShell::class)
class AdbPhoneProbe : PhoneProbe {
    private suspend fun run(s: TvSession, line: ShellLine, cap: Int = 1024 * 1024): String =
        s.exec(line, ExecSpec(timeoutMs = 60_000, stdoutCap = cap, retry = RetryClass.IDEMPOTENT_READ)).stdout

    override suspend fun apps(s: TvSession): List<PhoneApp> {
        return parseApps(run(s, APPS, 4 * 1024 * 1024))
    }

    // A section's own "-- NAME" sub-sections, as the parsers' "== NAME".
    private fun inner(text: String) = text.replace(Regex("(?m)^-- "), "== ")

    // DETAILS: "  Package [pkg] (hash):" headers (one dumpsys) become "== pkg"; a package seen again
    // (the "Hidden system packages" part) is dropped. The older "-- pkg" form still reads.
    internal fun details(text: String): String {
        if (!text.contains("Package [")) return inner(text)
        val seen = HashSet<String>(); var keep = false
        return buildString {
            for (l in text.lines()) {
                val m = PACKAGE_HEADER.find(l)
                if (m != null) { keep = seen.add(m.groupValues[1]); if (keep) append("== ").append(m.groupValues[1]).append('\n'); continue }
                if (keep) append(l).append('\n')
            }
        }
    }

    fun parseApps(scriptOutput: String): List<PhoneApp> {
        val out = PhoneParsers.sections(scriptOutput)
        fun part(k: String) = out[k].orEmpty().joinToString("\n")
        return PhoneParsers.apps(part("PACKAGES"), part("LAUNCHER"), inner(part("APPOPS")), details(part("DETAILS")), part("FIRSTBOOT"), part("TZ"), part("NOTIFY"))
    }

    override suspend fun sideloaders(s: TvSession): List<PackageName> =
        run(s, SIDELOADERS).lines().mapNotNull { l -> l.trim().takeIf { tv.cleanyour.core.model.PACKAGE_RE.matches(it) }?.let { PackageName(it) } }

    override suspend fun roles(s: TvSession): PhoneRoles = PhoneParsers.roles(run(s, ROLES))

    override suspend fun lastUsed(s: TvSession): Map<PackageName, Long> = parseLastUsed(run(s, USAGE, 4 * 1024 * 1024))

    fun parseLastUsed(scriptOutput: String): Map<PackageName, Long> {
        val out = PhoneParsers.sections(scriptOutput)
        return PhoneParsers.lastUsed(out["USAGE"].orEmpty().joinToString("\n"), out["TZ"].orEmpty().joinToString("\n"))
    }

    override suspend fun recentlyInFront(s: TvSession, sinceMs: Long, nowMs: Long): List<InFront> {
        val out = PhoneParsers.sections(run(s, IN_FRONT, 2 * 1024 * 1024))
        fun part(k: String) = out[k].orEmpty().joinToString("\n")
        return PhoneParsers.inFront(part("EVENTS"), part("WINDOWS"), part("TZ"), nowMs).filter { it.atMs >= sinceMs }
    }

    companion object {
        private val PACKAGE_HEADER = Regex("^  Package \\[([^\\]]+)\\]")
        // Details use "-- pkg" inside the DETAILS section, turned back into "== pkg" for the parser.
        val APPS = ShellLine("echo '== PACKAGES'; pm list packages -3 -i -U -f; " +
            "echo '== LAUNCHER'; cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER; " +
            "echo '== APPOPS'; for o in 'SYSTEM_ALERT_WINDOW allow' 'REQUEST_INSTALL_PACKAGES allow' 'POST_NOTIFICATION ignore'; do echo \"-- \$o\"; appops query-op --user 0 \$o; done; " +
            // Bloatless 1.1.2: one dumpsys for every package, not one per app (a phone with 100+ apps took many seconds).
            "echo '== DETAILS'; dumpsys package packages | grep -E '^  Package \\[|firstInstallTime|^ *User 0:'; " +
            // Bloatless 1.1.2: Android 13+ keeps notifications as a per-uid mode, which query-op does not list.
            "echo '== NOTIFY'; dumpsys appops --op POST_NOTIFICATION | grep -E '^  Uid |POST_NOTIFICATION: mode='; " +
            "echo '== FIRSTBOOT'; dumpsys package android | grep -m 1 firstInstallTime; echo '== TZ'; date +%z")
        // Bloatless 1.3.0: every interval's stats line (daily, weekly, monthly, yearly); the newest use wins.
        val USAGE = ShellLine("echo '== USAGE'; dumpsys usagestats | grep -E ' package=[^ ]+ totalTimeUsed='; echo '== TZ'; date +%z")
        val SIDELOADERS = ShellLine("appops query-op --user 0 REQUEST_INSTALL_PACKAGES allow")
        val ROLES = ShellLine("for r in SMS DIALER HOME ASSISTANT; do echo \"== \$r\"; cmd role get-role-holders --user 0 android.app.role.\$r; done; " +
            "echo '== IME'; settings get secure default_input_method")
        val IN_FRONT = ShellLine("echo '== EVENTS'; dumpsys usagestats | grep -E 'type=(ACTIVITY_RESUMED|MOVE_TO_FOREGROUND)' | tail -n 200; " +
            "echo '== WINDOWS'; dumpsys window windows | grep -E '^  Window #|package=| ty=|mViewVisibility='; echo '== TZ'; date +%z")
    }
}
