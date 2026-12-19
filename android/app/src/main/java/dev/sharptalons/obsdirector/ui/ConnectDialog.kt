package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.FoundPc
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.net.Discovery
import dev.sharptalons.obsdirector.net.Protocol
import kotlinx.coroutines.delay

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = T.accent, unfocusedBorderColor = T.control, focusedTextColor = T.text, unfocusedTextColor = T.text,
    cursorColor = T.accent, focusedContainerColor = T.ground, unfocusedContainerColor = T.ground,
    focusedLabelColor = T.muted, unfocusedLabelColor = T.muted, focusedPlaceholderColor = T.muted, unfocusedPlaceholderColor = T.muted,
)

private val ipPattern = Regex("^(25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}$")

/**
 * The one place to connect: opened from the connect icon in the top bar (or the Connect
 * buttons that stand in for it). Tap a PC to connect to it. The first time, someone at the PC
 * presses Allow in OBS; after that a tap is all it takes. It closes itself once connected.
 */
@Composable
fun ConnectDialog(onDismiss: () -> Unit) {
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

    var typed by remember { mutableStateOf<List<FoundPc>>(emptyList()) }
    var typing by remember { mutableStateOf(false) }
    var ip by remember { mutableStateOf("") }
    var ipError by remember { mutableStateOf<String?>(null) }
    var tapped by remember { mutableStateOf<String?>(null) }
    // Counts down while a search runs, so the button can say so.
    var searching by remember { mutableIntStateOf(6) }
    var searchRun by remember { mutableIntStateOf(0) }
    LaunchedEffect(searchRun) { searching = 6; while (searching > 0) { delay(1000); searching-- } }

    // Only what the scan finds now, plus an address typed in during this visit.
    val pcs = (found + typed).distinctBy { it.ip }

    LaunchedEffect(link) { if (tapped != null && link == LinkState.CONNECTED) onDismiss() }

    // the first time, ask what to call this phone before connecting: OBS shows it on its Allow question
    var naming by remember { mutableStateOf<FoundPc?>(null) }
    val connectTo = { p: FoundPc ->
        if (!settings.nameChosen) naming = p
        else {
            tapped = p.ip
            Director.connect(p)
        }
    }
    naming?.let { p ->
        NameSheet(context, settings.deviceName, onDismiss = { naming = null }) { name ->
            Prefs.update { it.copy(deviceName = name, nameChosen = true) }
            naming = null
            tapped = p.ip
            Director.connect(p)
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(horizontal = 12.dp).fillMaxWidth().heightIn(max = 720.dp)
                .clip(RoundedCornerShape(28.dp)).background(T.surface)
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // a Material You header: a cookie with the Wi-Fi mark, the title, and how it works
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.size(64.dp).clip(CookieShape(10, 0.05f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Wifi, null, tint = T.onPrimaryContainer, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(48.dp).clip(CircleShape).background(T.raised).clickable(role = androidx.compose.ui.semantics.Role.Button) { onDismiss() }
                    .semantics { contentDescription = "Close" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, null, tint = T.text2)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Connect to OBS", style = Type.display.copy(fontSize = 28.sp, lineHeight = 34.sp), modifier = Modifier.semantics { heading() })
                Text("Tap a PC to connect. The first time, someone at the PC presses Allow in OBS.", style = Type.body.copy(color = T.text2))
            }

            // the PCs the scan finds, with a tonal Search again
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("PCs on this network", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
                    modifier = Modifier.weight(1f).semantics { heading() })
                Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (searching > 0) T.raised else T.secondaryContainer)
                    .clickable(enabled = searching == 0, role = androidx.compose.ui.semantics.Role.Button) {
                        discovery.search(); typed.forEach { discovery.probe(it.ip) }; searchRun++
                    }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Refresh, null, tint = if (searching > 0) T.muted else T.onSecondaryContainer, modifier = Modifier.size(18.dp))
                    Text(if (searching > 0) "Searching…" else "Search again", style = Type.body.copy(fontWeight = FontWeight.SemiBold,
                        color = if (searching > 0) T.muted else T.onSecondaryContainer))
                }
            }
            if (pcs.isEmpty()) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surfaceHigh).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(if (searching > 0) Icons.Outlined.Wifi else Icons.Outlined.WifiOff, null, tint = T.text2)
                    Text(
                        if (searching > 0) "Looking for OBS… Make sure OBS is open on the PC, with the plugin installed, on the same Wi-Fi as this phone."
                        else "No PC found. Check OBS is open and on the same network, press Search again, or type the address below.",
                        style = Type.body.copy(color = T.text2),
                    )
                }
            }
            // Material You's list: one rounded group, split by 2 dp gaps
            if (pcs.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                pcs.forEach { p ->
                    val isTarget = current?.ip == p.ip && link != LinkState.DISCONNECTED
                    val status = when {
                        isTarget && link == LinkState.CONNECTED -> RowStatus.Connected
                        isTarget && waiting != null -> RowStatus.Waiting(waiting ?: "")
                        isTarget -> RowStatus.Connecting
                        tapped == p.ip && error != null -> RowStatus.Failed(error ?: "")
                        else -> RowStatus.Idle
                    }
                    PcRow(p, status, onDisconnect = { Director.disconnect() }) { if (status !is RowStatus.Connected) connectTo(p) }
                }
            }

            // or type its address: a tonal row, then a pill field with a round Connect key
            if (!typing) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CircleShape).background(T.surfaceHigh)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { typing = true }.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Outlined.Edit, null, tint = T.primary, modifier = Modifier.size(20.dp))
                    Text("Type the PC's address", style = Type.row.copy(fontWeight = FontWeight.Medium, color = T.primary))
                }
            } else {
                val go = {
                    if (!ipPattern.matches(ip)) ipError = "That doesn't look like an address. It's four numbers with dots, like 192.168.1.24."
                    else {
                        val pc = pcs.firstOrNull { it.ip == ip } ?: FoundPc("PC at $ip", ip, Protocol.CONTROL_PORT, lastSeen = 0)
                        if (typed.none { it.ip == ip }) typed = typed + pc
                        discovery.probe(ip) // learn its name
                        connectTo(pc)
                        ip = ""; typing = false
                    }
                }
                Text("The address shows in OBS, under Tools, OBS Director", style = Type.meta.copy(color = T.text2))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).heightIn(min = 56.dp).clip(CircleShape).background(T.raised).padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
                        if (ip.isEmpty()) Text("192.168.1.24", style = Type.mono.copy(fontSize = 16.sp, color = T.muted))
                        BasicTextField(ip, { ip = it.filter { c -> c.isDigit() || c == '.' }.take(15); ipError = null }, Modifier.fillMaxWidth()
                            .semantics { contentDescription = "PC address" },
                            singleLine = true, textStyle = Type.mono.copy(fontSize = 16.sp, color = T.text), cursorBrush = SolidColor(T.primary),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { go() }))
                    }
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(T.primary)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { go() }.semantics { contentDescription = "Connect" },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Power, null, tint = T.onPrimary)
                    }
                }
                ipError?.let { Text(it, style = Type.small.copy(color = T.negative)) }
            }

            Text("This phone shows in OBS as \"${settings.deviceName}\". Change that in Settings, Connection.", style = Type.meta,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

private sealed class RowStatus {
    data object Idle : RowStatus()
    data object Connecting : RowStatus()
    data class Waiting(val message: String) : RowStatus()
    data object Connected : RowStatus()
    data class Failed(val message: String) : RowStatus()
}

@Composable
private fun PcRow(p: FoundPc, status: RowStatus, onDisconnect: () -> Unit, onClick: () -> Unit) {
    val found = p.lastSeen > 0L
    // a cookie toned by the state: blue connected, amber connecting or waiting, red failed, grey otherwise
    val tone = when (status) {
        is RowStatus.Connected -> Tint(T.primaryContainer, T.onPrimaryContainer)
        is RowStatus.Waiting, is RowStatus.Connecting -> Tints.amber
        is RowStatus.Failed -> Tints.rec
        else -> Tint(T.secondaryContainer, T.onSecondaryContainer)
    }
    val (line, lineInk) = when (status) {
        is RowStatus.Connected -> "Connected" + (if (p.plugin.isNotBlank()) " · plugin ${p.plugin}" else "") to Tints.ok.ink
        is RowStatus.Connecting -> "Connecting…" to Tints.amber.ink
        is RowStatus.Waiting -> status.message.ifBlank { "Waiting for Allow in OBS" } to Tints.amber.ink
        is RowStatus.Failed -> status.message to Tints.rec.ink
        else -> (if (found) "Ready to connect" else "Typed in, not found by the scan") to T.text2
    }
    Row(
        Modifier.fillMaxWidth().background(if (status is RowStatus.Connected) T.primaryContainer.copy(alpha = 0.45f) else T.surfaceHigh)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = if (status is RowStatus.Connected) null else "Connect", onClick = onClick)
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(48.dp).clip(CookieShape(8, 0.06f)).background(tone.bg), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Computer, null, tint = tone.ink, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p.name, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
            Text(p.ip, style = Type.monoSmall.copy(color = T.text2))
            Text(line, style = Type.body.copy(fontSize = 13.sp, color = lineInk, fontWeight = FontWeight.Medium),
                modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
        }
        when (status) {
            is RowStatus.Connected -> Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(T.raised)
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { onDisconnect() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.WifiOff, null, tint = T.text, modifier = Modifier.size(18.dp))
                Text("Disconnect", style = Type.body.copy(fontWeight = FontWeight.SemiBold))
            }
            is RowStatus.Connecting, is RowStatus.Waiting -> androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = Tints.amber.ink, strokeWidth = 2.5.dp)
            else -> Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.text2, modifier = Modifier.size(22.dp))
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
 * Asked once, before the first connection: what OBS and everyone at the desk call this phone.
 * The box starts with the default; type a name, tap a suggestion, or keep the default.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun NameSheet(context: android.content.Context, current: String, onDismiss: () -> Unit, onConnect: (String) -> Unit) {
    val default = remember { friendlyDeviceName(context, current) }
    var name by remember { mutableStateOf(default) }
    val clean = name.trim().take(40)
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.surface,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PhoneAndroid, null, tint = T.onPrimaryContainer, modifier = Modifier.size(28.dp))
            }
            Text("Name this phone", style = Type.cardTitle.copy(fontSize = 22.sp), modifier = Modifier.semantics { heading() })
            Text("This is how OBS and everyone at the desk will see this phone: on the Allow question at the PC, in the Desk chat and next to the clips it marks.",
                style = Type.body.copy(color = T.text2))
            PillField(name, { name = it.take(40) }, "Name in OBS",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (clean.isNotEmpty()) onConnect(clean) }))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Camera 1", "Camera 2", "Sound desk", "Livestream", "Pastor\u2019s phone").forEach { sug ->
                    Text(sug, style = Type.small.copy(color = T.text2),
                        modifier = Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, T.outlineVariant, RoundedCornerShape(8.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { name = sug }.padding(horizontal = 12.dp).wrapContentHeight())
                }
            }
            PrimaryButton(if (clean.isEmpty()) "Type a name" else "Connect as \u201c$clean\u201d", Icons.Outlined.Power, Modifier.fillMaxWidth(),
                enabled = clean.isNotEmpty()) { onConnect(clean) }
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button) { onConnect(default) },
                contentAlignment = Alignment.Center) {
                Text("Keep the default name", style = Type.bodyLarge.copy(color = T.primary, fontWeight = FontWeight.SemiBold))
            }
            Text("You can change it any time in Settings, Connection.", style = Type.small.copy(color = T.muted))
        }
    }
}
