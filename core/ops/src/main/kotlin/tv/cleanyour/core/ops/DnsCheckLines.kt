package tv.cleanyour.core.ops

import tv.cleanyour.core.model.DNS_HOST_RE

// Bloatless 1.0.9 (Block ads): whether the TV still resolves names after its Private DNS changed.
// Up to five tries, two seconds apart, while Android validates the new DNS host. Only the resolved
// "PING host (ip)" line is printed; an unknown host prints nothing. The line always ends exit 0, so
// a network that drops ICMP (no reply, ping exits 1) is not mistaken for broken DNS.
internal object DnsCheckLines {
    const val PROBE_HOST = "connectivitycheck.gstatic.com"

    fun check(host: String): String {
        require(DNS_HOST_RE.matches(host)) { "not a DNS host name" }
        return "for i in 1 2 3 4 5; do ping -c 1 -W 3 ${ShellTokens.quote(host)} 2>&1 | grep -m 1 '^PING ' && break; sleep 2; done; true"
    }
}
