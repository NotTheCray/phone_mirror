package dev.phonemirror.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import dev.phonemirror.protocol.Framing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Browses the local network for PCs running the Phone Mirror receiver (mDNS). */
class PcFinder(ctx: Context) {
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    /**
     * Callbacks run on the main thread. NsdManager may still deliver callbacks after stop(); an
     * executor that was shut down rejects them and the RejectedExecutionException kills the whole
     * app (including a running mirror session). The main executor never shuts down.
     */
    private val executor = ctx.mainExecutor
    /** mDNS instance name → PC id, to remove the right entry when a service is lost. */
    private val idsByService = mutableMapOf<String, String>()
    private val _pcs = MutableStateFlow<List<PcInfo>>(emptyList())
    val pcs: StateFlow<List<PcInfo>> = _pcs
    private val infoCallbacks = mutableMapOf<String, NsdManager.ServiceInfoCallback>()
    private var discovering = false

    private var discovery: NsdManager.DiscoveryListener? = null

    private fun newListener() = object : NsdManager.DiscoveryListener {
        override fun onStartDiscoveryFailed(type: String, code: Int) { discovering = false }
        override fun onStopDiscoveryFailed(type: String, code: Int) {}
        override fun onDiscoveryStarted(type: String) {}
        override fun onDiscoveryStopped(type: String) {}
        override fun onServiceFound(info: NsdServiceInfo) = resolve(info)
        override fun onServiceLost(info: NsdServiceInfo) {
            val id = idsByService.remove(info.serviceName)
            _pcs.update { list -> list.filterNot { it.id == id } }
            if (Build.VERSION.SDK_INT >= 34) infoCallbacks.remove(info.serviceName)?.let {
                runCatching { nsd.unregisterServiceInfoCallback(it) }
            }
        }
    }

    fun start() {
        if (discovering) return
        discovering = true
        // a fresh listener each time: re-using one before onDiscoveryStopped throws "listener already in use"
        val l = newListener().also { discovery = it }
        runCatching { nsd.discoverServices(Framing.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l) }
            .onFailure { discovering = false }
    }

    fun stop() {
        if (!discovering) return
        discovering = false
        discovery?.let { l -> runCatching { nsd.stopServiceDiscovery(l) } }
        discovery = null
        if (Build.VERSION.SDK_INT >= 34) {
            infoCallbacks.values.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } }
        }
        infoCallbacks.clear()
    }

    private fun publish(info: NsdServiceInfo, host: java.net.InetAddress?) {
        if (!discovering) return // late callback after stop()
        host ?: return
        val attrs = info.attributes
        val id = attrs["id"]?.toString(Charsets.UTF_8) ?: info.serviceName
        val name = attrs["name"]?.toString(Charsets.UTF_8) ?: info.serviceName
        val pc = PcInfo(id, name, host, info.port)
        idsByService[info.serviceName] = id
        _pcs.update { list -> list.filterNot { it.id == id } + pc }
    }

    private fun resolve(info: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= 34) {
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(code: Int) {}
                override fun onServiceUpdated(si: NsdServiceInfo) {
                    val host = si.hostAddresses.firstOrNull { it is java.net.Inet4Address } ?: si.hostAddresses.firstOrNull()
                    publish(si, host)
                }
                override fun onServiceLost() {}
                override fun onServiceInfoCallbackUnregistered() {}
            }
            infoCallbacks[info.serviceName] = cb
            runCatching { nsd.registerServiceInfoCallback(info, executor, cb) }
        } else {
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo, code: Int) {}
                override fun onServiceResolved(si: NsdServiceInfo) = publish(si, @Suppress("DEPRECATION") si.host)
            })
        }
    }
}
