package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.offset

import androidx.compose.foundation.layout.isImeVisible

import androidx.compose.material.icons.automirrored.outlined.Chat

import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.NavigationBarItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.MainIntents
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.update.UpdateController
import kotlinx.coroutines.delay

@Composable
fun AppShell() {
    var screen by rememberSaveable { mutableStateOf(MainIntents.startScreen ?: "monitor") }
    var openFile by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(MainIntents.startScreen) {
        // a link gets a fresh mark each time, so the same session asked for twice is gone to twice
        MainIntents.startScreen?.let { MainIntents.startOpen?.let { f -> openFile = f + "#" + System.nanoTime(); MainIntents.startOpen = null }; screen = it; MainIntents.startScreen = null }
    }
    val link by Director.link.collectAsState()
    val pc by Director.pc.collectAsState()
    val alerts by Director.alerts.collectAsState()
    val toast by Director.toast.collectAsState()
    val lostAt by Director.lostAt.collectAsState()
    val retry by Director.retry.collectAsState()
    val reconnected by Director.reconnectedAfterMs.collectAsState()
    val recordings by ClipStore.recordings.collectAsState()
    val latency by Director.latencyMs.collectAsState()
    val awaiting by Director.awaitingApproval.collectAsState()

    val settings by Prefs.settings.collectAsState()
    // The connect pop-up, from the connect icon in the top bar. On first run (no PC paired
    // yet) it opens by itself, once.
    var connectOpen by rememberSaveable { mutableStateOf(false) }
    var firstRunShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!firstRunShown && settings.lastIp.isBlank() && link == LinkState.DISCONNECTED) { connectOpen = true; firstRunShown = true }
    }
    if (connectOpen) ConnectDialog(onDismiss = { connectOpen = false })
    // the PC wants the booth's PIN from this phone, the first time
    val pinAsk by Director.pinAsk.collectAsState()
    pinAsk?.let { PinDialog(it) }
    val disconnectedMonitor = screen == "monitor" && link == LinkState.DISCONNECTED
    // The update prompt waits while the connect pop-up is up.
    val pendingUpdate = UpdateController.update
    if (UpdateController.updatePrompt && pendingUpdate != null && !connectOpen) UpdateDialog(pendingUpdate)
    // the three steps (Connect, Listen, Clip), once, the first time the app is connected
    if (!settings.walkthroughSeen && link == LinkState.CONNECTED && !connectOpen && !(UpdateController.updatePrompt && pendingUpdate != null))
        Walkthrough { Prefs.update { it.copy(walkthroughSeen = true) } }
    // confirmations are Android's own snackbar, which screen readers announce by themselves
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    LaunchedEffect(toast) {
        val t = toast ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(t)
        Director.clearToast()
    }

    // Back steps out to Monitor from the other tabs. On Monitor, Back is Android's own (with its
    // predictive preview of going home): the app goes to the background and carries on. The one
    // exception is while the mix is on: then the first Back says so, and a second within 2.5 s
    // stops listening, so a stray swipe can't cut the sound. Disconnecting and exiting are in the
    // header's menu and the notification. Before Android 12, Back would close the screen, so there
    // it sends the app to the background instead, as Android 12 does by itself.
    androidx.activity.compose.BackHandler(enabled = screen != "monitor") {
        screen = "monitor"
    }
    val activity = androidx.activity.compose.LocalActivity.current as? dev.sharptalons.obsdirector.MainActivity
    val listeningNow by Director.listening.collectAsState()
    var backAt by remember { mutableLongStateOf(0L) }
    val guardMix = listeningNow && link != LinkState.DISCONNECTED
    androidx.activity.compose.BackHandler(enabled = screen == "monitor" && (guardMix || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S)) {
        val t = android.os.SystemClock.elapsedRealtime()
        when {
            !guardMix -> activity?.moveTaskToBack(true)
            t - backAt < 2500 -> { backAt = 0L; Director.setListening(false); Director.toast("Monitoring stopped") }
            else -> { backAt = t; Director.toast("Press Back again to stop monitoring") }
        }
    }

    if (screen == "stage") {
        StageScreen(onExit = { screen = "monitor" })
        return
    }

    // phones get tabs at the bottom; tablets, unfolded phones and landscape get a rail at the side
    val wide = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
    // the dot on Recordings: OBS is recording now (sessions are always live while connected)
    val obsRecording = Director.status.collectAsState().value.recActive && link == LinkState.CONNECTED
    val tab = when (screen) { "recordings", "recording" -> "recordings"; "config" -> "config"; "desk" -> "desk"; "monitor", "stream" -> "monitor"; else -> "monitor" }
    val unread by Director.deskUnreadCount.collectAsState()
    val unreadAlert by Director.deskUnreadAlert.collectAsState()
    val deskBadge = if (unread > 0) (if (unread > 99) "99+" else "$unread") else null
    val deskBadgeColor = when (unreadAlert) { 2 -> T.negative; 1 -> T.warning; else -> T.positive }
    val deskBadgeSays = when (unreadAlert) { 2 -> "including a severe alert"; 1 -> "including an alert"; else -> null }
    // Material's own navigation: a bar at the bottom on a phone, a rail at the side when wide
    val destinations = listOf(
        Dest("monitor", "Monitor", Icons.Outlined.Headphones, null),
        Dest("recordings", "Recordings", Icons.Outlined.VideoLibrary, if (obsRecording) "•" else null, says = if (obsRecording) "Recording now" else null),
        Dest("desk", "Desk", Icons.AutoMirrored.Outlined.Chat, deskBadge, deskBadgeColor, listOfNotNull(deskBadge?.let { "$it unread" }, deskBadgeSays).joinToString(", ").ifEmpty { null }),
        Dest("config", "Settings", Icons.Outlined.Settings, null),
    )
    val go: (String) -> Unit = { screen = it }

    // The app draws edge to edge, so Android doesn't shrink it for the keyboard; this lifts the
    // screen above the keyboard instead, so the chat box stays in sight while typing.
    Column(Modifier.fillMaxSize().background(T.ground).windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
        // the debug build says so on every screen
        // The top bar (connection, Stage mode, connect) belongs to Monitor. The other screens have
        // their own title and give the room to their content; Settings has the OBS PC row.
        if (screen == "monitor") HeadBar(link, pc, latency, awaiting, onStage = { screen = "stage" }, onConnect = { connectOpen = true },
            onDisconnect = { Director.disconnect() }, onExit = { activity?.exitApp() })
        // Off Monitor there is no top bar, so say so here when the connection isn't healthy
        else if (link != LinkState.CONNECTED) ConnectionStrip(link, pc?.name, awaiting) { connectOpen = true }
        // Alerts don't sit on top of the screens: they notify, and show up in the Desk chat.
        val top: (@Composable () -> Unit)? = null
        Row(Modifier.weight(1f).fillMaxWidth()) {
        if (wide) {
            androidx.compose.material3.NavigationRail(containerColor = T.surface, modifier = Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.navigationBars)) {
                Spacer(Modifier.height(4.dp))
                destinations.forEach { d ->
                    androidx.compose.material3.NavigationRailItem(selected = tab == d.id, onClick = { go(d.id) }, icon = { DestIcon(d) }, label = { Text(d.label) },
                        colors = androidx.compose.material3.NavigationRailItemDefaults.colors(selectedIconColor = T.onSecondaryContainer, selectedTextColor = T.text, indicatorColor = T.secondaryContainer, unselectedIconColor = T.text2, unselectedTextColor = T.text2),
                        modifier = Modifier.semantics { d.says?.let { stateDescription = it } }, interactionSource = rememberTapSource())
                }
            }
            androidx.compose.material3.VerticalDivider(color = T.rule)
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            // the content keeps a phone's reading width
            // a phone's reading width; Recordings may use more on a tablet
            val content = Modifier.fillMaxHeight().widthIn(max = if (wide && (screen == "recordings" || screen == "recording")) 840.dp else 640.dp).fillMaxWidth()
            when (screen) {
                // one screen for recordings and their clips; "recording" opens one of them
                "recording", "recordings" -> RecordingsScreen(content, top, focus = if (screen == "recording") openFile else null, onMonitor = { screen = "monitor" })
                "desk" -> DeskScreen(content)
                else -> Column(content.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    top?.invoke()
                    when {
                        screen == "stream" -> {
                            RoundIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to Monitor", T.text) { screen = "monitor" }
                            StreamScreen()
                        }
                        screen == "config" -> SettingsScreen(onConnect = { connectOpen = true })
                        disconnectedMonitor -> NotConnected { connectOpen = true }
                        else -> MonitorScreen(onOpenRecording = { openFile = it + "#" + System.nanoTime(); screen = "recording" }, onOpenStream = { screen = "stream" })
                    }
                    // room under Monitor for its floating Clip button
                    Spacer(Modifier.height(if (screen == "monitor" && !disconnectedMonitor) 96.dp else 24.dp))
                }
            }

            // Monitor's floating Clip button, above the tabs, only once the one in its Clip card has scrolled out of view
            if (screen == "monitor" && !disconnectedMonitor && !clipButtonInView.value) ClipFab(Modifier.align(Alignment.BottomEnd).padding(16.dp))

            androidx.compose.material3.SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp).widthIn(max = 560.dp)) { data ->
                androidx.compose.material3.Snackbar(data, containerColor = T.inverseSurface, contentColor = T.inverseOnSurface, shape = RoundedCornerShape(8.dp))
            }
        }
        }

        // the player of a clip or an AAC file stays above the tabs on every screen while it plays
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 640.dp)) { Column { MiniPlayer(); VideoHost() } }
        }
        // the clip editor, a page of its own over everything, opened from a clip's sheet or the player
        ClipEditorHost()
        ClipStudioHost()

        // the tabs step aside while the keyboard is up, as in a chat app
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        val keyboard = WindowInsets.isImeVisible
        if (!wide && !keyboard) {
            // Material You's navigation bar: the surface container, with a pill behind the chosen tab
            androidx.compose.material3.NavigationBar(containerColor = T.surface, tonalElevation = 0.dp) {
                destinations.forEach { d ->
                    NavigationBarItem(selected = tab == d.id, onClick = { go(d.id) }, icon = { DestIcon(d) },
                        label = { Text(d.label, style = Type.label.copy(fontWeight = if (tab == d.id) FontWeight.Bold else FontWeight.Medium, color = androidx.compose.ui.graphics.Color.Unspecified)) },
                        colors = androidx.compose.material3.NavigationBarItemDefaults.colors(selectedIconColor = T.onSecondaryContainer, selectedTextColor = T.text, indicatorColor = T.secondaryContainer, unselectedIconColor = T.text2, unselectedTextColor = T.text2),
                        modifier = Modifier.semantics { d.says?.let { stateDescription = it } }, interactionSource = rememberTapSource())
                }
            }
        }
    }
}

/** A place in the navigation, with its badge: "•" while OBS records, or an unread count. */
private data class Dest(val id: String, val label: String, val icon: ImageVector, val badge: String?, val badgeColor: Color = T.positive, val says: String? = null)

@Composable
private fun DestIcon(d: Dest) {
    androidx.compose.material3.BadgedBox(badge = {
        when {
            d.badge == "•" -> androidx.compose.material3.Badge(containerColor = T.negative, modifier = Modifier.clearAndSetSemantics { })
            d.badge != null -> androidx.compose.material3.Badge(containerColor = d.badgeColor, contentColor = T.onBadge, modifier = Modifier.clearAndSetSemantics { }) { Text(d.badge) }
        }
    }) { Icon(d.icon, null) }
}

/** Monitor while no PC is connected: reconnect to the last PC in one tap, or pick another. */
@Composable
private fun NotConnected(onConnect: () -> Unit) {
    val settings by Prefs.settings.collectAsState()
    val error by Director.error.collectAsState()
    ScreenTitle("Not connected", sub = "Connect this phone to the OBS PC to listen, watch and mark clips")
    Section {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LeadIcon(Icons.Outlined.Cast)
            Column(Modifier.weight(1f)) {
                val name = settings.lastPcName.ifBlank { "PC at ${settings.lastIp}" }
                Text(if (settings.lastIp.isNotBlank()) name else "No PC yet", style = Type.lead.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier.semantics { heading() })
                Text(if (settings.lastIp.isNotBlank()) "The last PC this phone used" else "Find the OBS PC on this Wi-Fi", style = Type.support)
            }
        }
        if (settings.lastIp.isNotBlank()) {
            val name = settings.lastPcName.ifBlank { "PC at ${settings.lastIp}" }
            PrimaryButton("Connect again", Icons.Outlined.Power, Modifier.fillMaxWidth()) {
                Director.connect(dev.sharptalons.obsdirector.core.FoundPc(name, settings.lastIp, settings.lastPort, lastSeen = 0))
            }
            OutlineButton("Choose another PC", Icons.Outlined.Cast, Modifier.fillMaxWidth()) { onConnect() }
        } else {
            PrimaryButton("Find PCs", Icons.Outlined.Cast, Modifier.fillMaxWidth()) { onConnect() }
        }
        error?.let { Text(it, style = Type.small.copy(color = T.negative)) }
    }
    GroupLabel("How it works", Modifier.padding(top = 4.dp))
    Section {
        HowStep("1", "Open OBS on the PC", "The OBS Director plugin has to be installed there.")
        HowStep("2", "Use the same Wi-Fi", "This phone and the PC need to be on the same network.")
        HowStep("3", "Allow this phone", "The first time, OBS asks whether to let this phone in. Click Allow on the PC.")
        HowStep("4", "Listen and mark clips", "Turn on Listen to hear the mix. Tap Clip at a good moment, and End when it's over.")
    }
}

@Composable
fun HowStep(n: String, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.semantics(mergeDescendants = true) { }) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Tints.blue.bg), contentAlignment = Alignment.Center) {
            Text(n, style = Type.label.copy(color = Tints.blue.ink, fontWeight = FontWeight.Bold))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body.copy(fontWeight = FontWeight.Medium))
            Text(body, style = Type.support)
        }
    }
}

/** A slim line at the top of Recordings, Desk, Settings and Stream while the connection isn't healthy. */
@Composable
private fun ConnectionStrip(link: LinkState, pcName: String?, waiting: String?, onConnect: () -> Unit) {
    val (text, tint) = when (link) {
        LinkState.LOST -> "Connection to ${pcName ?: "the PC"} lost · reconnecting" to Tints.amber
        LinkState.CONNECTING -> (if (waiting != null) "Waiting for Allow in OBS on ${pcName ?: "the PC"}" else "Connecting to ${pcName ?: "the PC"}…") to Tints.amber
        else -> "Not connected to OBS" to Tints.neutral
    }
    // a tinted pill under the status bar: a dot, what's happening, and Connect while nothing is trying
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp).heightIn(min = 52.dp).clip(RoundedCornerShape(20.dp)).background(tint.bg)
            .clickable(role = Role.Button, onClickLabel = "Connect", onClick = onConnect)
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (link == LinkState.DISCONNECTED) T.muted else T.warning))
        Text(text, style = Type.body.copy(color = tint.ink, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
        if (link == LinkState.DISCONNECTED) Text("Connect", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimary),
            modifier = Modifier.heightIn(min = 40.dp).clip(CircleShape).background(T.primary).padding(horizontal = 16.dp).wrapContentHeight())
        else androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 10.dp).size(18.dp), color = tint.ink, strokeWidth = 2.dp)
    }
}
