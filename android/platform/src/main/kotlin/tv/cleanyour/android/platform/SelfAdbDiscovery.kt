package tv.cleanyour.android.platform

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import tv.cleanyour.core.discovery.Discovery
import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.discovery.DiscoverySource
import tv.cleanyour.core.discovery.FoundTv
import tv.cleanyour.core.discovery.ServiceRef
import java.net.Inet4Address
import kotlin.coroutines.resume

// Bloatless 1.1.0 (self-mode): this phone's own Wireless debugging services. NsdDiscovery leaves the
// phone's own addresses out on purpose (so a phone never lists itself as a TV); this one keeps ONLY
// them, for the ADB TLS services, at the phone's own network address. Used by the phone flows, never by TV Setup.
class SelfAdbDiscovery(context: Context) : Discovery {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val net = MutableStateFlow(DiscoveryEvent.NetworkState(onWifi = true, subnet = null))

    override fun discover(): Flow<DiscoveryEvent> = callbackFlow {
        val queue = Channel<Pair<NsdServiceInfo, DiscoverySource>>(Channel.UNLIMITED)
        var pairing: ServiceRef? = null
        var connect: ServiceRef? = null
        // A new "Pair with code" dialog re-registers the same service name on a new port, and NsdManager does not
        // report a name it already found: resolve the known services again every 2 s and pass on a changed port.
        val known = java.util.concurrent.ConcurrentHashMap<String, Pair<NsdServiceInfo, DiscoverySource>>()
        launch {
            while (true) {
                kotlinx.coroutines.delay(2_000)
                known.values.forEach { queue.trySend(it) }
            }
        }
        launch {
            for ((info, source) in queue) {
                known["${info.serviceType}/${info.serviceName}"] = info to source
                val resolved = withTimeoutOrNull(5_000) { resolve(info) } ?: continue
                @Suppress("DEPRECATION")
                val addrs = if (Build.VERSION.SDK_INT >= 34) resolved.hostAddresses else listOfNotNull(resolved.host)
                val own = OwnAddresses.current()
                // adbd listens on the phone's network address, not on loopback (the emulator refused 127.0.0.1).
                val host = addrs.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }.firstOrNull { it in own && !it.startsWith("127.") } ?: continue
                val ref = ServiceRef(resolved.serviceName, host, resolved.port)
                if (ref == (if (source == DiscoverySource.ADB_TLS_PAIRING) pairing else connect)) continue   // nothing new
                if (source == DiscoverySource.ADB_TLS_PAIRING) pairing = ref else connect = ref
                trySend(DiscoveryEvent.Found(FoundTv(host, "This phone", null, setOf(source), null, pairing, connect, System.currentTimeMillis())))
            }
        }
        val listeners = TYPES.map { (type, source) ->
            object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) { queue.trySend(info to source) }
                override fun onServiceLost(info: NsdServiceInfo) {}
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }.also { l -> runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) } }
        }
        awaitClose { listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }; queue.close() }
    }

    private suspend fun resolve(info: NsdServiceInfo): NsdServiceInfo? = suspendCancellableCoroutine { cont ->
        val l = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { if (cont.isActive) cont.resume(null) }
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) { if (cont.isActive) cont.resume(serviceInfo) }
        }
        @Suppress("DEPRECATION")
        runCatching { nsd.resolveService(info, l) }.onFailure { if (cont.isActive) cont.resume(null) }
    }

    override suspend fun probe5555(host: String, timeoutMs: Long): Boolean = false
    override fun network(): StateFlow<DiscoveryEvent.NetworkState> = net

    companion object {
        private val TYPES = listOf("_adb-tls-pairing._tcp" to DiscoverySource.ADB_TLS_PAIRING, "_adb-tls-connect._tcp" to DiscoverySource.ADB_TLS_CONNECT)
    }
}
