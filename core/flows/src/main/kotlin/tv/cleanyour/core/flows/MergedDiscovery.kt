package tv.cleanyour.core.flows

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge
import tv.cleanyour.core.discovery.Discovery
import tv.cleanyour.core.discovery.DiscoveryEvent

// Bloatless 1.1.0 (phones): other phones on the network (the shared discovery) plus this phone's own
// Wireless debugging services (SelfAdbDiscovery); the network state and probes are the first one's.
class MergedDiscovery(private val main: Discovery, private val extra: Discovery) : Discovery {
    override fun discover(): Flow<DiscoveryEvent> = merge(main.discover(), extra.discover())
    override suspend fun probe5555(host: String, timeoutMs: Long): Boolean = main.probe5555(host, timeoutMs)
    override fun network(): StateFlow<DiscoveryEvent.NetworkState> = main.network()
}
