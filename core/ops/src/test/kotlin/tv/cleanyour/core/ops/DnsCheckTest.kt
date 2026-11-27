package tv.cleanyour.core.ops

import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.SettingKey
import tv.cleanyour.core.model.SettingsNs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Bloatless 1.0.9 (Block ads): the read that tells whether the TV still resolves names after its
// Private DNS changed. It passes on the resolved "PING host (ip)" line, whatever the ping itself
// answers, so a network that drops ICMP does not count as broken DNS.
class DnsCheckTest {
    private val renderer = ShellRenderer()
    private val op = Op.CheckDns(DnsCheckLines.PROBE_HOST)

    @Test fun rendersOneReadOnlyLine() {
        val r = renderer.render(op)
        assertEquals(Privilege.READ, r.privilege)
        assertEquals(listOf(DnsCheckLines.check(DnsCheckLines.PROBE_HOST)), r.lines.map { it.text })
        assertNull(r.transfer)
        assertNull(r.verify)
        assertTrue(r.timeoutMs >= 20_000L)
        assertNull(renderer.inverse(op, tv.cleanyour.core.model.Prior()))
    }

    @Test fun aResolvedNameWithNoReplyPasses() {
        assertEquals(VerifyResult.Ok, renderer.check(op, "PING connectivitycheck.gstatic.com (142.250.4.94) 56(84) bytes of data.\n", null))
    }

    @Test fun anUnknownHostFails() {
        assertIs<VerifyResult.Mismatch>(renderer.check(op, "ping: unknown host connectivitycheck.gstatic.com\n", null))
        assertIs<VerifyResult.Mismatch>(renderer.check(op, "", null))
    }

    @Test fun aHostOutsideTheShapeIsRefused() {
        assertFailsWith<RenderRefused> { renderer.render(Op.CheckDns("a;rm -rf /")) }
    }

    @Test fun theHostIsQuotedAndTheLineAlwaysEndsWell() {
        val line = DnsCheckLines.check("dns.adguard-dns.com")
        assertTrue("ping -c 1 -W 3 'dns.adguard-dns.com' 2>&1" in line)
        assertTrue(line.endsWith("; true"))
        assertFalse("\$(" in line)
    }

    @Test fun settingShapes() {
        assertEquals(SettingsNs.GLOBAL, SettingKey.PRIVATE_DNS_MODE.ns)
        assertEquals("private_dns_mode", SettingKey.PRIVATE_DNS_MODE.key)
        assertEquals("private_dns_specifier", SettingKey.PRIVATE_DNS_SPECIFIER.key)
        val mode = SettingKey.PRIVATE_DNS_MODE.valueShape
        assertTrue(mode.matches("hostname")); assertTrue(mode.matches("off")); assertTrue(mode.matches("opportunistic"))
        assertFalse(mode.matches("strict"))
        val host = SettingKey.PRIVATE_DNS_SPECIFIER.valueShape
        assertTrue(host.matches("dns.adguard-dns.com"))
        assertFalse(host.matches("DNS.example.com")); assertFalse(host.matches("a b")); assertFalse(host.matches("-a.com"))
    }
}
