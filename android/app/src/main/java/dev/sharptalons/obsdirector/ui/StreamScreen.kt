package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.HealthIn
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Look
import dev.sharptalons.obsdirector.core.PhoneStorage
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.bytesText
import dev.sharptalons.obsdirector.core.congestionWord
import dev.sharptalons.obsdirector.core.streamVerdict
import dev.sharptalons.obsdirector.core.wifiLook
import dev.sharptalons.obsdirector.core.wifiKnown
import dev.sharptalons.obsdirector.core.hoursText
import dev.sharptalons.obsdirector.update.Updates

/**
 * Stream and PC, one page: a verdict first (fine, or the worst thing and what to do), then the stream, the OBS PC and
 * this phone in one scroll. Opened from Monitor's facts (scrolled to [focus]: "stream", "pc" or "phone"); Back goes
 * where it came from.
 */
@Composable
fun StreamScreen(focus: String?, onBack: () -> Unit) {
    val status by Director.status.collectAsState()
    val health by Director.health.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val latency by Director.latencyMs.collectAsState()
    val link by Director.link.collectAsState()
    val alerts by Director.alerts.collectAsState()
    val pc by Director.pc.collectAsState()
    val canControl by Director.canControl.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    rememberTicker(1000)
    val context = LocalContext.current
    val space = remember { mutableStateOf(PhoneStorage.read(context)) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); space.value = PhoneStorage.read(context) } }
    val app = Updates.CURRENT_VERSION.substringBefore('-')
    val drops = Director.dropoutsLastMinute()
    val v = streamVerdict(HealthIn(link == LinkState.CONNECTED, link == LinkState.LOST, status.streamActive, status.streamDurationMs, status.dropped, status.totalFrames,
        Director.droppedLastMinute(status), settings.dropsPerMinute, status.congestion, status.cpu, status.renderLag, status.encodeLag,
        Director.diskHoursLeft(status), settings.diskHours, latency, drops, Director.pluginVersion, app, space.value.freeBytes.takeIf { space.value.totalBytes > 0 } ?: Long.MAX_VALUE,
        obsClosed = obsClosed && link == LinkState.CONNECTED))
    // OBS closed: the stream and the PC have no figures now, only the last ones seen, so they show –
    val gone = obsClosed && link == LinkState.CONNECTED
    fun obs(v: String) = if (gone) "–" else v
    val quiet = link != LinkState.CONNECTED
    fun ink(row: String) = if (quiet) T.muted else lookInk(v.lookOf(row))
    val groups = remember { mapOf("stream" to BringIntoViewRequester(), "pc" to BringIntoViewRequester(), "phone" to BringIntoViewRequester()) }
    LaunchedEffect(focus) { focus?.let { groups[it]?.bringIntoView() } }

    Column(Modifier.semantics { paneTitle = "Stream and PC" }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", T.text, onBack)
            Text("Stream and PC", style = Type.title.copy(fontWeight = FontWeight.Normal), modifier = Modifier.padding(start = 4.dp).semantics { heading() })
        }
        // the verdict: worst first, from today's limits only
        val tint = when { v.quiet && v.look != Look.FINE -> Tints.neutral; v.look == Look.RED -> Tints.rec; v.look == Look.AMBER -> Tints.amber; v.quiet -> Tints.neutral; else -> Tints.ok }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tint.bg).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(when { v.problems.isNotEmpty() -> Icons.Outlined.WarningAmber; v.quiet -> Icons.Outlined.Info; else -> Icons.Outlined.CheckCircle }, null, tint = tint.ink, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(v.title, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = tint.ink))
                    Text(v.line, style = Type.body.copy(color = tint.ink))
                    if (v.problems.size > 1) Text("And ${v.problems.size - 1} more below", style = Type.small.copy(color = tint.ink))
                }
            }
            // Tell the desk, where today offers it: on a warning that is a live alert with words for the desk
            val alert = v.problems.firstOrNull()?.alertId?.let { id -> alerts.firstOrNull { it.id == id && it.deskText != null } }
            if (alert != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextKey("Tell the desk", tint.ink) { Director.deskAboutAlert(alert) } }
        }

        // ---------------- the stream
        Column(Modifier.bringIntoViewRequester(groups.getValue("stream")), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GroupHead("Stream")
        val pct = if (status.totalFrames > 0) status.dropped * 100.0 / status.totalFrames else 0.0
        Rows(listOf(
            Triple("Live for", obs(if (status.streamActive) Director.tc(status.streamDurationMs) else "Off air"), ink("")),
            Triple("Bitrate", obs(if (status.streamActive) "%,d kb/s".format(status.streamKbps.toInt()) else "–"), ink("")),
            Triple("Dropped frames", obs(if (status.streamActive) "${status.dropped} · ${"%.1f".format(pct)}%" else "–"), ink("dropped")),
            Triple("Congestion", obs(if (status.streamActive) congestionWord(status.congestion) else "–"), ink("congestion")),
        ))
        // the chart takes no room until there is stream data
        if (health.isNotEmpty() && !gone) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Dropped each minute", style = Type.body.copy(color = T.text2))
            val bars = health.takeLast(30)
            Canvas(Modifier.fillMaxWidth().height(64.dp).semantics {
                contentDescription = "Dropped frames per minute, last 30 minutes: most recent ${bars.lastOrNull() ?: 0}, highest ${bars.maxOrNull() ?: 0}"
            }) {
                val n = 30; val gap = 3f
                val w = (size.width - gap * (n - 1)) / n
                val top = (bars.maxOrNull() ?: 0).coerceAtLeast(settings.dropsPerMinute).toFloat().coerceAtLeast(1f)
                drawRect(T.chartEmpty, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
                bars.forEachIndexed { i, d ->
                    val x = (n - bars.size + i) * (w + gap)
                    val h = (size.height * d / top).coerceAtLeast(4f)
                    val c = when { d > settings.dropsPerMinute -> T.warning; d > 0 -> T.primary; else -> T.chartEmpty }
                    drawRoundRect(c, Offset(x, size.height - h), Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2.5f))
                }
            }
            Row { Text("30 min ago", style = Type.small, modifier = Modifier.weight(1f)); Text("now", style = Type.small) }
        }
        // ending the stream is rare and serious: a hold, never a tap
        if (status.streamActive && canControl && !quiet && !gone) HoldButton("Hold to end the stream", Icons.Outlined.PowerSettingsNew, 2000, Modifier.fillMaxWidth()) { Director.streamStop() }
        if (health.isNotEmpty() && !gone) Explain("One bar a minute. Amber means it crossed your alert level (${settings.dropsPerMinute} a minute, set in Settings › Warnings).")
        }

        // ---------------- the OBS PC
        Column(Modifier.bringIntoViewRequester(groups.getValue("pc")), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GroupHead("OBS PC")
        val hours = Director.diskHoursLeft(status)
        Rows(listOf(
            Triple("Processor", obs("%.0f%%".format(status.cpu)), ink("cpu")),
            Triple("Frame rate", obs("%.2f".format(status.fps)), ink("")),
            Triple("Render lag", obs("${status.renderLag} frames"), ink("render")),
            Triple("Encoder lag", obs("${status.encodeLag} frames"), ink("encoder")),
            Triple("Disk left for recording", obs(hours?.let { hoursText(it) } ?: "–"), ink("disk")),
            Triple("Scene", obs(status.scene.ifBlank { "–" }), ink("")),
        ))
        Explain("Render and encoder lag count frames OBS couldn't keep up with. Anything above 0 that keeps rising means the PC is struggling.")
        }

        // ---------------- this phone
        Column(Modifier.bringIntoViewRequester(groups.getValue("phone")), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GroupHead("This phone")
        val wifi = wifiKnown(latency, link != LinkState.CONNECTED) || (drops > 0 && link == LinkState.CONNECTED)
        val match = Director.pluginVersion.isNotBlank() && Director.pluginVersion == app
        Rows(listOf(
            // nothing measured yet on this connection, or lost: no figure rather than a made-up "Good · 0 ms"
            Triple("Wi-Fi", if (!wifi) "–" else when (wifiLook(drops, latency)) { Look.FINE -> "Good"; Look.AMBER -> "Weak"; else -> "Poor" }, ink("wifi")),
            Triple("Delay to the PC", if (!wifi) "–" else "$latency ms", ink("wifi")),
            Triple("Audio dropouts, last minute", if (link == LinkState.LOST) "–" else "$drops", ink("wifi")),
            Triple("Space left on this phone", if (space.value.totalBytes > 0) bytesText(space.value.freeBytes) else "–", lookInk(v.lookOf("space"))),
            Triple("PC address", pc?.ip ?: "–", ink("")),
            Triple("Plugin and app", Director.pluginVersion.ifBlank { "–" } + if (match) " · match" else if (Director.pluginVersion.isNotBlank()) " · different" else "", ink("versions")),
        ))
        Explain("This is the link between this phone and the OBS PC, not the stream's internet connection.")
        }
    }
}

@Composable
private fun GroupHead(text: String) {
    Text(text, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.text2), modifier = Modifier.padding(start = 4.dp, top = 10.dp).semantics { heading() })
}

@Composable
private fun Explain(text: String) = Text(text, style = Type.small, modifier = Modifier.padding(horizontal = 4.dp))

/** A group's figures: one rounded block, rows split by 2 dp of the ground; a value takes the colour of the problem it caused. */
@Composable
private fun Rows(rows: List<Triple<String, String, androidx.compose.ui.graphics.Color>>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEach { (label, value, ink) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(T.surface).semantics(mergeDescendants = true) { }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, style = Type.bodyLarge, modifier = Modifier.weight(1f))
                Text(value, style = Type.figure.copy(color = ink, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 200.dp))
            }
        }
    }
}
