package dev.sharptalons.obsdirector.core

import android.content.Context
import dev.sharptalons.obsdirector.net.Discovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Listens for beacons on [Director]'s behalf: one job at a time, over with [stop]. */
internal class PcFinder(context: Context, private val scope: CoroutineScope) {
    private val discovery = Discovery(context)
    private var job: Job? = null
    private var following = false

    /** Tells [at] each address the PC with [id] is heard at. */
    @Synchronized
    fun follow(id: String, at: (String) -> Unit) {
        if (following && job?.isActive == true) return
        job?.cancel() // a [learn] still waiting would stop the listening when it ended
        following = true
        discovery.search()
        job = scope.launch { discovery.pcs.collect { pcs -> pcs.firstOrNull { it.id == id }?.let { at(it.ip) } } }
    }

    /** Asks the PC at [ip] who it is and tells [id] its id; given up after 10 s. */
    @Synchronized
    fun learn(ip: String, id: (String) -> Unit) {
        stop()
        following = false
        discovery.search()
        discovery.probe(ip)
        job = scope.launch {
            val found = withTimeoutOrNull(10_000) { discovery.pcs.first { pcs -> pcs.any { it.ip == ip && it.id.isNotBlank() } } }
            found?.first { it.ip == ip }?.let { id(it.id) }
            discovery.stop()
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        discovery.stop()
    }
}
