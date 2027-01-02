package dev.sharptalons.obsdirector.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.FoundPc
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.net.Discovery
import dev.sharptalons.obsdirector.net.Protocol
import kotlinx.coroutines.delay

/**
 * The one place to connect (box 9), from the connect icon in the top bar and the keys that stand in for it: the PCs the
 * scan finds, the last one used first with the bright Connect; Search again; the PC's address typed in, folding open in
 * place. After Connect the same sheet waits for Allow at the PC, says it's connected and closes. A refusal brings the
 * list back with the reason in red above it. While on a PC it is about that connection: "Connected to Booth" (address,
 * plugin, delay), the name OBS shows, Choose another PC (the list again) and Disconnect, which asks first when it would end
 * a recording or a clip; while the connection is lost, "Reconnecting to Booth" with Try now.
 */
@Composable
fun ConnectSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val discovery = remember { Discovery(context) }
    val settings by Prefs.settings.collectAsState()
    DisposableEffect(Unit) {
        // A fresh list every time: only PCs that answer now are shown.
        discovery.search()
        onDispose { discovery.stop() }
    }
    val found by discovery.pcs.collectAsState()
    val link by Director.link.collectAsState()
    val current by Director.pc.collectAsState()
    val error by Director.error.collectAsState()
    val waiting by Director.awaitingApproval.collectAsState()
    val pinAsk by Director.pinAsk.collectAsState()
    val looking by Director.looking.collectAsState()

    // what was typed or tapped stays through a turn of the screen or a dropped connection
    var typedIps by rememberSaveable { mutableStateOf(listOf<String>()) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var ip by rememberSaveable { mutableStateOf("") }
    var ipError by rememberSaveable { mutableStateOf<String?>(null) }
    var tapped by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by rememberSaveable { mutableStateOf<String?>(null) } // the address to connect to once named, or "" to rename only
    var leaving by rememberSaveable { mutableStateOf<String?>(null) } // the address asked about in "Leave Booth?"
    var connectedShown by rememberSaveable { mutableStateOf(false) }
    // while on a PC the box is about that connection; Choose another PC shows the list instead, Disconnect may ask first
    var choosing by rememberSaveable { mutableStateOf(false) }
    var leavingOff by rememberSaveable { mutableStateOf(false) }
    val latency by Director.latencyMs.collectAsState()
    // counts down while a search runs, so the key can say so
    var searching by remember { mutableIntStateOf(6) }
    var searchRun by remember { mutableIntStateOf(0) }
    LaunchedEffect(searchRun) { searching = 6; while (searching > 0) { delay(1000); searching-- } }

    // only what the scan finds now, plus addresses typed in during this visit; the last PC used first
    val typed = typedIps.map { a -> found.firstOrNull { it.ip == a } ?: FoundPc("PC at $a", a, Protocol.CONTROL_PORT, lastSeen = 0) }
    val pcs = (found + typed).distinctBy { it.ip }.sortedBy { if (it.ip == settings.lastIp) 0 else 1 }

    fun connect(p: FoundPc) { tapped = p.ip; connectedShown = false; leaving = null; Director.connect(p) }
    // leaving the PC this phone is on would end what runs here: say what, and ask first
    val clipRunning by Director.clipStart.collectAsState()
    val status by Director.status.collectAsState()
    val onAPc = current != null && link != LinkState.DISCONNECTED
    val ends = if (!onAPc) null else leaveWarning(if (clipRunning != null) Director.nextClipName() else null, status.recActive && Director.sessionId != null)
    // the first time, ask what to call this phone before connecting: OBS shows it on its Allow question
    val connectTo = { p: FoundPc ->
        when {
            // the PC already connected: nothing to do but close
            current?.ip == p.ip && link == LinkState.CONNECTED -> onDismiss()
            ends != null && current?.ip != p.ip -> leaving = p.ip
            !settings.nameChosen -> naming = p.ip
            else -> connect(p)
        }
    }
    val leavingTo = leaving?.let { a -> pcs.firstOrNull { it.ip == a } ?: FoundPc("PC at $a", a, Protocol.CONTROL_PORT, lastSeen = 0) }

    // connected after a tap here: say so for a moment, then close
    LaunchedEffect(link, tapped) { if (tapped != null && link == LinkState.CONNECTED) { connectedShown = true; delay(900); onDismiss() } }

    val target = pcs.firstOrNull { it.ip == tapped } ?: current?.takeIf { it.ip == tapped }
    val trying = tapped != null && current?.ip == tapped && pinAsk == null && (link == LinkState.CONNECTING || waiting != null)
    val done = tapped != null && link == LinkState.CONNECTED && connectedShown
    // a refusal or a failure after a tap here; asking for the PIN is not one (its own box asks)
    val failed = error?.takeIf { tapped != null && link == LinkState.DISCONNECTED && pinAsk == null }
    val pcName = target?.name ?: "the PC"
    val where = listOfNotNull(target?.name, target?.ip).joinToString(" · ")

    val here = current?.name ?: "the PC"
    val onIt = current != null && (link == LinkState.CONNECTED || link == LinkState.LOST) && tapped == null && !choosing && leavingTo == null
    val (title, sub) = when {
        (leavingTo != null || (leavingOff && onIt)) && ends != null && !trying -> "Leave $here?" to (if (status.recActive) "OBS on $here is recording." else "A clip is running on $here.")
        onIt && link == LinkState.LOST -> "Reconnecting to $here" to current!!.ip
        onIt -> "Connected to $here" to listOfNotNull(current!!.ip, Director.pluginVersion.ifBlank { current!!.plugin }.takeIf { it.isNotBlank() }?.let { "plugin $it" },
            latency.takeIf { it > 0 }?.let { "$it ms" }).joinToString(" · ")
        done -> "Connected" to where
        trying && waiting != null -> "Waiting for Allow" to where
        trying && looking -> "Looking for $pcName" to where
        trying -> "Connecting…" to where
        else -> "Connect to OBS" to "The first time, someone at the PC presses Allow in OBS."
    }
    // the list of PCs, reached from the connection's box: Back, the key or the system's, returns there while still on that PC
    val canGoBack = choosing && tapped == null && leavingTo == null && current != null && (link == LinkState.CONNECTED || link == LinkState.LOST)
    val asking = (leavingTo != null || (leavingOff && onIt)) && ends != null && !trying && !done
    val disconnect = { Director.disconnect(); onDismiss() }
    BoxSheet(title, sub, onClose = onDismiss,
        main = when {
            asking && leavingTo != null -> BoxKey("Connect to ${leavingTo.name}") { (if (!settings.nameChosen) { naming = leavingTo.ip; leaving = null } else connect(leavingTo)) }
            asking -> BoxKey("Disconnect", name = "Disconnect from $here") { disconnect() }
            onIt && link == LinkState.LOST -> BoxKey("Try now") { connect(current!!) }
            onIt -> BoxKey("Choose another PC") { choosing = true }
            else -> null
        },
        second = when {
            asking -> BoxKey("Stay") { leaving = null; leavingOff = false }
            onIt -> BoxKey("Disconnect", name = "Disconnect from $here") { if (ends != null) leavingOff = true else disconnect() }
            trying -> BoxKey("Cancel", name = "Cancel connecting") { Director.disconnect(); tapped = null }
            canGoBack -> BoxKey("Back", name = "Back to $here") { choosing = false }
            else -> null
        }) {
        androidx.activity.compose.BackHandler(enabled = canGoBack && naming == null) { choosing = false }
        if (asking) {
            ends!!.forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    Text("•", style = Type.bodyLarge.copy(color = T.text2))
                    Text(line, style = Type.bodyLarge)
                }
            }
            Text("Recordings keep everything saved so far.", style = Type.body.copy(color = T.text2))
            return@BoxSheet
        }
        if (onIt) {
            ShowsAs(settings.deviceName) { naming = "" }
            return@BoxSheet
        }
        if (trying || done) {
            PhoneToPc(still = done)
            Text(when {
                done -> "Connected to $pcName."
                waiting != null -> "OBS on $pcName is asking about ${settings.deviceName}. Someone at the PC presses Allow. Once only."
                looking -> "It connects by itself once the PC is on, with OBS or the OBS Director app open."
                else -> "Reaching $pcName…"
            }, style = Type.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
            return@BoxSheet
        }
        failed?.let { BoxError(it) }
        // the PCs the scan finds, and Search again
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("PCs on this network", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.text2), modifier = Modifier.weight(1f))
            Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(enabled = searching == 0, role = Role.Button) {
                discovery.search(); typedIps.forEach { discovery.probe(it) }; searchRun++
            }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Refresh, null, tint = if (searching > 0) T.muted else T.primary, modifier = Modifier.size(18.dp))
                Text(if (searching > 0) "Searching…" else "Search again", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (searching > 0) T.muted else T.primary))
            }
        }
        if (pcs.isEmpty()) Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (searching > 0) Icons.Outlined.Wifi else Icons.Outlined.WifiOff, null, tint = T.text2)
            Text(if (searching > 0) "Looking for OBS… Make sure OBS is open on the PC, with the plugin installed, on the same Wi-Fi as this phone."
                else "No PC found. Check OBS is open and on the same network, press Search again, or type the address below.", style = Type.body.copy(color = T.text2))
        }
        pcs.forEachIndexed { i, p ->
            val connectedHere = current?.ip == p.ip && link == LinkState.CONNECTED
            PcRow(p, last = p.ip == settings.lastIp, bright = i == 0, connected = connectedHere, onDisconnect = { Director.disconnect() }) { connectTo(p) }
            HorizontalDivider(color = T.rule)
        }
        // or type its address: a row that folds open in place, with today's checks
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = if (typing) "Fold" else "Open") { typing = !typing }
            .semantics { stateDescription = if (typing) "Open" else "Folded" },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Outlined.Edit, null, tint = T.text2, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text("Type the PC's address", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                Text("It shows in OBS, under Tools, OBS Director", style = Type.body.copy(fontSize = 13.sp, color = T.text2))
            }
            Icon(if (typing) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = T.text2)
        }
        if (typing) {
            val go = {
                val clean = ip.trim()
                ipError = addressProblem(clean)
                if (ipError == null) {
                    val pc = pcs.firstOrNull { it.ip == clean } ?: current?.takeIf { it.ip == clean } ?: FoundPc("PC at $clean", clean, Protocol.CONTROL_PORT, lastSeen = 0)
                    if (clean !in typedIps) typedIps = typedIps + clean
                    discovery.probe(clean) // learn its name
                    connectTo(pc)
                    ip = ""; typing = false
                }
            }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(T.raised)
                    .border(if (ipError != null) 2.dp else 0.dp, if (ipError != null) T.negative else T.raised, RoundedCornerShape(16.dp)).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.CenterStart) {
                    if (ip.isEmpty()) Text("192.168.1.24", style = Type.mono.copy(fontSize = 16.sp, color = T.muted))
                    BasicTextField(ip, { ip = it.filter { c -> c.isDigit() || c == '.' }.take(15); ipError = null }, Modifier.fillMaxWidth().focusRequester(focus)
                        .semantics { contentDescription = "PC address" },
                        singleLine = true, textStyle = Type.mono.copy(fontSize = 16.sp, color = T.text), cursorBrush = SolidColor(T.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { go() }))
                }
                Text("Connect", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimary),
                    modifier = Modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(T.primary)
                        .clickable(role = Role.Button, onClickLabel = "Connect to this address") { go() }.padding(horizontal = 18.dp).wrapContentHeight())
            }
            ipError?.let { BoxError(it) }
        }
        HorizontalDivider(color = T.rule)
        ShowsAs(settings.deviceName) { naming = "" }
    }
    naming?.let { a ->
        val first = a.isNotEmpty()
        NameSheet(context, settings.deviceName, firstTime = first, onDismiss = { naming = null }) { name ->
            Prefs.update { it.copy(deviceName = name, nameChosen = true) }
            naming = null
            if (first) (pcs.firstOrNull { it.ip == a } ?: FoundPc("PC at $a", a, Protocol.CONTROL_PORT, lastSeen = 0)).let { connect(it) }
        }
    }
}

/** "Shows in OBS as Ama's phone" with Change name: what OBS's Allow question and its list call this phone. */
@Composable
private fun ShowsAs(name: String, onChange: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Shows in OBS as $name", style = Type.body.copy(color = T.text2), modifier = Modifier.weight(1f))
        BoxTextKey(BoxKey("Change name", onClick = onChange), wide = false)
    }
}

@Composable
private fun PcRow(p: FoundPc, last: Boolean, bright: Boolean, connected: Boolean, onDisconnect: () -> Unit, onConnect: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Outlined.Computer, null, tint = if (connected) T.primary else T.text2, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 2)
            val line = when {
                connected -> "Connected" + (if (p.plugin.isNotBlank()) " · plugin ${p.plugin}" else "")
                last -> "Used last · ${p.ip}"
                p.lastSeen > 0L -> p.ip
                else -> "${p.ip} · typed in, not found by the scan"
            }
            Text(line, style = Type.body.copy(fontSize = 13.sp, color = if (connected) Tints.ok.ink else T.text2))
        }
        val (label, act) = if (connected) "Disconnect" to onDisconnect else "Connect" to onConnect
        val on = bright && !connected
        Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (on) T.onPrimary else T.onSecondaryContainer),
            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (on) T.primary else T.secondaryContainer)
                .clickable(role = Role.Button, onClickLabel = "$label ${p.name}", onClick = act).padding(horizontal = 18.dp).wrapContentHeight())
    }
}

/** Phone … PC: two cookies with three dots between them that move gently while waiting; still when the phone asks for less movement. */
@Composable
private fun PhoneToPc(still: Boolean) {
    val quiet = still || reduceMotion()
    val t = if (quiet) null else rememberInfiniteTransition(label = "dots").animateFloat(0f, 3f, infiniteRepeatable(tween(1200), RepeatMode.Restart), label = "dot")
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(76.dp).clip(CookieShape(10, 0.06f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.PhoneAndroid, null, tint = T.onPrimaryContainer, modifier = Modifier.size(32.dp))
        }
        if (still) Icon(Icons.Outlined.CheckCircle, null, tint = Tints.ok.ink, modifier = Modifier.size(28.dp))
        else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { i ->
                val lit = t?.value?.let { it.toInt() == i } ?: true
                Box(Modifier.size(8.dp).alpha(if (lit) 1f else 0.35f).clip(CircleShape).background(T.text2))
            }
        }
        Box(Modifier.size(76.dp).clip(CookieShape(10, 0.06f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Computer, null, tint = T.onPrimaryContainer, modifier = Modifier.size(32.dp))
        }
    }
}

/** The phone's own name from Android ("Ama's Galaxy S24"), else the model the app used before. */
internal fun friendlyDeviceName(context: android.content.Context, current: String): String {
    if (current != android.os.Build.MODEL) return current // already chosen
    val own = runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
    return own?.trim()?.takeIf { it.isNotEmpty() }?.take(40) ?: current
}

/**
 * Name this phone (box 10): asked once before the first connection ([firstTime]: Connect as … or Keep the default
 * name), and from Settings or the connect box to change it later (a new name shows from the next connection).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NameSheet(context: android.content.Context, current: String, firstTime: Boolean, onDismiss: () -> Unit, onName: (String) -> Unit) {
    val default = remember { friendlyDeviceName(context, current) }
    var name by rememberSaveable { mutableStateOf(default) }
    val clean = name.trim().take(40)
    BoxSheet("Name this phone", "OBS, the desk and your clips show this name.", onClose = onDismiss,
        main = BoxKey(when { clean.isEmpty() -> "Type a name"; firstTime -> "Connect as \u201c$clean\u201d"; else -> "Save the name" },
            if (firstTime) Icons.Outlined.Power else null, enabled = clean.isNotEmpty()) { onName(clean) },
        second = if (firstTime) BoxKey("Keep the default name") { onName(default) } else null) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Box(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(18.dp)).background(T.raised).border(2.dp, T.primary, RoundedCornerShape(18.dp))
            .padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
            BasicTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Name in OBS" },
                singleLine = true, textStyle = Type.bodyLarge.copy(fontSize = 18.sp, color = T.text), cursorBrush = SolidColor(T.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (clean.isNotEmpty()) onName(clean) }))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Camera 1", "Camera 2", "Sound desk", "Livestream", "Pastor\u2019s phone").forEach { sug ->
                Text(sug, style = Type.body.copy(color = T.text),
                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, T.outlineVariant, RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClickLabel = "Use this name") { name = sug }.padding(horizontal = 16.dp).wrapContentHeight())
            }
        }
        Text(if (firstTime) "It shows on the Allow question at the PC, in the Desk chat and next to the clips it marks. Change it any time in Settings."
            else "A new name shows from the next connection.", style = Type.body.copy(fontSize = 13.sp, color = T.text2))
    }
}

/**
 * Booth PIN (box 11): the PC asks a phone it hasn't allowed yet for the booth's four numbers before OBS asks anyone to
 * press Allow. Four boxes and the number keyboard; it connects by itself after the fourth. A wrong PIN shakes once,
 * clears and says so. Stays open while it checks, and closes once the PC lets the phone in or asks for Allow.
 */
@Composable
internal fun PinSheetHost() {
    val ask by Director.pinAsk.collectAsState()
    val link by Director.link.collectAsState()
    val waiting by Director.awaitingApproval.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(ask) { ask?.let { open = true; message = it } }
    LaunchedEffect(link, waiting) { if (open && (link == LinkState.CONNECTED || waiting != null)) open = false }
    if (open) PinSheet(message, onClose = {
        open = false
        Director.cancelPin()
        if (Director.link.value == LinkState.CONNECTING) Director.disconnect()
    })
}

@Composable
private fun PinSheet(message: String, onClose: () -> Unit) {
    val wrong by Director.pinWrong.collectAsState()
    val pc = Director.pc.collectAsState().value?.name ?: Prefs.settings.collectAsState().value.lastPcName.ifBlank { "the PC" }
    var pin by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    var said by rememberSaveable { mutableStateOf<String?>(null) }
    val seen = rememberSaveable { mutableIntStateOf(wrong) }
    var shakes by remember { mutableIntStateOf(0) }
    LaunchedEffect(wrong) {
        if (wrong > seen.intValue) { seen.intValue = wrong; pin = ""; sent = false; shakes++; said = "That PIN isn't right. Ask the person at the PC and try again." }
    }
    // after the fourth number the PC may stop answering, or refuse for another reason: no new PIN question comes, only the
    // reason. Say it here, clear the numbers and let the person try again (rather than "Checking…" for ever)
    val link by Director.link.collectAsState()
    val error by Director.error.collectAsState()
    val ask by Director.pinAsk.collectAsState()
    LaunchedEffect(link, error, ask) {
        if (sent && link == LinkState.DISCONNECTED && error != null && ask == null) { pin = ""; sent = false; shakes++; said = error }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(sent) { if (!sent) runCatching { focus.requestFocus() } }
    BoxSheet("Booth PIN", "To connect to $pc. Ask the person at the PC.", onClose = onClose) {
        BasicTextField(pin, { v ->
            if (sent) return@BasicTextField
            pin = v.filter { it.isDigit() }.take(4); said = null
            if (pin.length == 4) { sent = true; Director.sendPin(pin) }
        }, Modifier.fillMaxWidth().focusRequester(focus).semantics {
            // a screen reader hears how many are in, never which: the booth's PIN on a phone in a booth
            contentDescription = "Booth PIN, 4 numbers"; stateDescription = "${pin.length} of 4 numbers in"; password()
        },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done), singleLine = true,
            decorationBox = { inner ->
                // the field itself stays out of sight: the four boxes show what is typed
                Box(Modifier.size(1.dp).alpha(0f)) { inner() }
                Row(Modifier.fillMaxWidth().shakeOn(shakes).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                    repeat(4) { i ->
                        val here = i == pin.length && !sent
                        Box(Modifier.size(64.dp, 76.dp).clip(RoundedCornerShape(18.dp)).background(T.raised)
                            .border(2.dp, if (here) T.primary else T.raised, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                            // a dot for each number typed, as the old box did: the numbers themselves aren't shown
                            if (i < pin.length) Box(Modifier.size(16.dp).clip(CircleShape).background(T.text))
                        }
                    }
                }
            })
        said?.let { BoxError(it, center = true) }
        Text(if (sent) "Checking with $pc…" else "Connects by itself after the fourth number. Once this phone is allowed, it isn't asked again.",
            style = Type.body.copy(color = T.text2), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
        // the PC's own words, only when they say more than the box's title does
        if (pinWordsAddSomething(message) && said == null && !sent) Text(message, style = Type.body.copy(fontSize = 13.sp, color = T.muted), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth())
    }
}
