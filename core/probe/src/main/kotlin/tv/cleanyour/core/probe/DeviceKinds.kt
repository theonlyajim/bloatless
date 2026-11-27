package tv.cleanyour.core.probe

import tv.cleanyour.core.model.DeviceKind
import tv.cleanyour.core.session.ExecSpec
import tv.cleanyour.core.model.RawShell
import tv.cleanyour.core.session.RetryClass
import tv.cleanyour.core.model.ShellLine
import tv.cleanyour.core.session.TvSession

// Bloatless 1.1.0 (RFC-PHONE-1): whether a connected device is a TV, a phone or a tablet, from
// ro.build.characteristics ("tv", "tablet,nosdcard", "default", ...) and the leanback feature.
fun interface DeviceKindReader { suspend fun kind(session: TvSession): DeviceKind }

@OptIn(RawShell::class)
object DeviceKinds : DeviceKindReader {
    val LINE = ShellLine("getprop ro.build.characteristics; pm has-feature android.software.leanback")

    fun of(characteristics: String, leanback: Boolean): DeviceKind {
        val parts = characteristics.lowercase().split(',').map { it.trim() }
        return when {
            leanback || "tv" in parts -> DeviceKind.TV
            "tablet" in parts -> DeviceKind.TABLET
            else -> DeviceKind.PHONE
        }
    }

    override suspend fun kind(session: TvSession): DeviceKind {
        val out = session.exec(LINE, ExecSpec(timeoutMs = 15_000, stdoutCap = 4096, retry = RetryClass.IDEMPOTENT_READ)).stdout.lines()
        return of(out.firstOrNull().orEmpty(), out.any { it.trim() == "true" })
    }
}
