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
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.MainIntents
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Permissions
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.update.UpdateController
import kotlinx.coroutines.delay

@Composable
fun AppShell() {
    var screen by rememberSaveable { mutableStateOf(MainIntents.startScreen ?: "monitor") }
    var openFile by rememberSaveable { mutableStateOf("") }
    // Stream and PC: where it was opened from (Back goes there) and the group to show
    var streamFrom by rememberSaveable { mutableStateOf("monitor") }
    var streamFocus by rememberSaveable { mutableStateOf<String?>(null) }
    /** Recordings with that session (or "file|clip") open: the one way in from Monitor. A fresh mark makes each ask new. */
    fun openSession(file: String) { openFile = file + "#" + System.nanoTime(); screen = "recording" }
    // Videos: where it was opened from (Back goes there)
    var videosFrom by rememberSaveable { mutableStateOf("recordings") }
    fun openVideos(from: String) { videosFrom = from; screen = "videos" }
    LaunchedEffect(MainIntents.startScreen) {
        // a link gets a fresh mark each time, so the same session asked for twice is gone to twice
        MainIntents.startScreen?.let { MainIntents.startOpen?.let { f -> openFile = f + "#" + System.nanoTime(); MainIntents.startOpen = null }; screen = it; MainIntents.startScreen = null }
    }
    val link by Director.link.collectAsState()
    val pc by Director.pc.collectAsState()
    val alerts by Director.alerts.collectAsState()
    val lostAt by Director.lostAt.collectAsState()
    val retry by Director.retry.collectAsState()
    val reconnected by Director.reconnectedAfterMs.collectAsState()
    val latency by Director.latencyMs.collectAsState()
    val awaiting by Director.awaitingApproval.collectAsState()

    val settings by Prefs.settings.collectAsState()
    // "Set up this phone", once, before anything else (the connect box, the guide and an update wait for it): on a new
    // phone, and once after the update that brought it. Not when everything is allowed already.
    val context = LocalContext.current
    var setupOpen by rememberSaveable {
        mutableStateOf(!settings.setupSeen && Permissions.needs(context).let { !Permissions.allowedOf(context, it).containsAll(it) })
    }
    LaunchedEffect(setupOpen) { if (!setupOpen && !Prefs.settings.value.setupSeen) Prefs.update { it.copy(setupSeen = true) } }
    if (setupOpen) {
        SetupScreen { setupOpen = false }
        return
    }
    // The connect pop-up, from the connect icon in the top bar. On first run (no PC paired
    // yet) it opens by itself, once.
    var connectOpen by rememberSaveable { mutableStateOf(false) }
    var firstRunShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!firstRunShown && settings.lastIp.isBlank() && link == LinkState.DISCONNECTED) { connectOpen = true; firstRunShown = true }
    }
    if (connectOpen) ConnectSheet(onDismiss = { connectOpen = false })
    // the PC wants the booth's PIN from this phone, the first time
    PinSheetHost()
    // The update prompt waits while the connect box is up.
    val pendingUpdate = UpdateController.update
    if (UpdateController.updatePrompt && pendingUpdate != null && !connectOpen) UpdateSheet(pendingUpdate)
    // the three steps (Connect, Listen, Clip), once, the first time the app is connected
    if (!settings.walkthroughSeen && link == LinkState.CONNECTED && !connectOpen && !(UpdateController.updatePrompt && pendingUpdate != null))
        GuideSheet { Prefs.update { it.copy(walkthroughSeen = true) } }
    // Edit note: one sheet over everything, whichever page or player opened it
    NoteSheetHost()
    // Share of one clip: one sheet the same way
    ShareHost()
    // confirmations are Android's own snackbar, which screen readers announce by themselves
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    SayMessages(snackbar, window = null, onOpen = ::openSession)

    // Back steps out to Monitor from the other tabs. On Monitor, Back is Android's own (with its
    // predictive preview of going home): the app goes to the background and carries on. The one
    // exception is while the mix is on: then the first Back says so, and a second within 2.5 s
    // stops listening, so a stray swipe can't cut the sound. Disconnecting and exiting are in the
    // header's menu and the notification. Before Android 12, Back would close the screen, so there
    // it sends the app to the background instead, as Android 12 does by itself.
    androidx.activity.compose.BackHandler(enabled = screen != "monitor") {
        screen = when (screen) { "stream" -> streamFrom; "videos" -> videosFrom; else -> "monitor" }
    }
    val activity = androidx.activity.compose.LocalActivity.current as? dev.sharptalons.obsdirector.MainActivity
    val listeningNow by Director.listening.collectAsState()
    var backAt by remember { mutableLongStateOf(0L) }
    val looking by Director.looking.collectAsState()
    val guardMix = listeningNow && link != LinkState.DISCONNECTED && !looking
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
    val tab = when (screen) { "recordings", "recording" -> "recordings"; "videos" -> if (videosFrom == "config") "config" else "recordings"; "config" -> "config"; "desk" -> "desk"; "stream" -> if (streamFrom == "desk") "desk" else "monitor"; else -> "monitor" }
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
        // Off Monitor there is no top bar, so say so here when the connection isn't healthy (not on Settings: its card says it)
        else if (link != LinkState.CONNECTED && screen != "config") ConnectionStrip(link, pc?.name, awaiting) { connectOpen = true }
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
            // Monitor's clip button floats over the page's bottom right, under the mini player; it goes away with the tabs
            // while the keyboard is up, and while a clip's Clip info shows. The page gets its height as room at the foot.
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            val typing = WindowInsets.isImeVisible
            val clipKey = screen == "monitor" && !typing && monitorClip.value == null && !looking
            var floatPx by remember { mutableIntStateOf(0) }
            val floatRoom = if (clipKey) with(androidx.compose.ui.platform.LocalDensity.current) { floatPx.toDp() } else 0.dp
            val scroll = rememberScrollState()
            // the content keeps a phone's reading width
            // a phone's reading width; Recordings may use more on a tablet
            val content = Modifier.fillMaxHeight().widthIn(max = if (wide && (screen == "recordings" || screen == "recording")) 840.dp else if (wide && screen == "config") 1040.dp else 640.dp).fillMaxWidth()
            // a clip opened from Monitor: its Clip info in Monitor's place, Back comes back
            if (screen == "monitor" && monitorClip.value != null) MonitorClipInfo(content) { openSession(it) }
            else when (screen) {
                // one screen for recordings and their clips; "recording" opens one of them
                "recording", "recordings" -> RecordingsScreen(content, top, focus = if (screen == "recording") openFile else null, onMonitor = { screen = "monitor" },
                    onVideos = { openVideos("recordings") })
                "videos" -> VideosPage(content, onBack = { screen = videosFrom }, onShow = ::openSession)
                "desk" -> DeskScreen(content, onOpenStream = { streamFrom = "desk"; streamFocus = it; screen = "stream" })
                // Settings keeps a scroll place for each of its pages
                "config" -> SettingsScreen(content, onConnect = { connectOpen = true }, onGo = { if (it == "videos") openVideos("config") else screen = it })
                else -> Column(content.verticalScroll(if (screen == "monitor") scroll else rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    top?.invoke()
                    when {
                        screen == "stream" -> StreamScreen(streamFocus) { screen = streamFrom }
                        else -> MonitorScreen(onOpenRecording = { if (it.isEmpty()) screen = "recordings" else openSession(it) },
                            onOpenStream = { streamFrom = "monitor"; streamFocus = it; screen = "stream" }, onConnect = { connectOpen = true })
                    }
                    Spacer(Modifier.height(if (screen == "monitor") maxOf(24.dp, floatRoom) else 24.dp))
                }
            }

            if (clipKey) Box(Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth()) {
                ClipFloat(Modifier.onSizeChanged { floatPx = it.height }, scrolled = { scroll.value })
            }
            MessageHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = floatRoom))
        }
        }

        // the player of a clip or an AAC file stays above the tabs on every screen while it plays
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 640.dp)) { Column { MiniPlayer(); VideoHost() } }
        }
        // the clip editor, a page of its own over everything, opened from a clip's sheet or the player
        ClipEditorHost()
        ClipStudioHost()
        CaptionsHost()
        VideoUpdateAsk()

        // the tabs step aside while the keyboard is up, as in a chat app
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        val keyboard = WindowInsets.isImeVisible
        if (!wide && !keyboard) {
            // Material You's navigation bar, 64 dp (and the gesture bar): the surface container, a faint line over it, a pill
            // behind the chosen tab. With large text it grows as it needs
            HorizontalDivider(thickness = 1.dp, color = T.rule)
            androidx.compose.material3.ShortNavigationBar(containerColor = T.surface) {
                // the names grow with the text size only as far as a tab's width allows: one size for all four, measured on the
                // widest name in bold, so none breaks inside a word or is cut (at normal text nothing changes)
                val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                val density = androidx.compose.ui.platform.LocalDensity.current
                val tabPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width / destinations.size - with(density) { 16.dp.roundToPx() }
                val labelStyle = remember(tabPx, density.fontScale) {
                    val bold = Type.label.copy(fontWeight = FontWeight.Bold)
                    val widest = destinations.maxOf { measurer.measure(it.label, bold, maxLines = 1, softWrap = false).size.width }
                    val fit = if (widest > tabPx && widest > 0) tabPx.toFloat() / widest else 1f
                    val l = Type.label
                    if (fit >= 1f) l else l.copy(fontSize = l.fontSize * fit, lineHeight = if (l.lineHeight.isSpecified) l.lineHeight * fit else l.lineHeight)
                }
                destinations.forEach { d ->
                    ShortNavigationBarItem(selected = tab == d.id, onClick = { go(d.id) }, icon = { DestIcon(d) },
                        label = { Text(d.label, style = labelStyle.copy(fontWeight = if (tab == d.id) FontWeight.Bold else FontWeight.Medium, color = androidx.compose.ui.graphics.Color.Unspecified),
                            maxLines = 1, softWrap = false) },
                        colors = androidx.compose.material3.ShortNavigationBarItemDefaults.colors(selectedIconColor = T.onSecondaryContainer, selectedTextColorTopIconPosition = T.text, selectedTextColorStartIconPosition = T.text, selectedIndicatorColor = T.secondaryContainer, unselectedIconColor = T.text2, unselectedTextColor = T.text2),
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

/**
 * Off Monitor, while not connected: one slim line, 36 dp, across the width under the status bar: a dot, what is happening, and
 * Connect at the right (a small spinner while it is trying). The whole line opens the connect box. Settings has none: its card says it.
 */
@Composable
private fun ConnectionStrip(link: LinkState, pcName: String?, waiting: String?, onConnect: () -> Unit) {
    val pc = pcName ?: "the PC"
    val looking by Director.looking.collectAsState()
    val text = if (looking) "Looking for $pc" else when (link) {
        LinkState.LOST -> "Reconnecting to $pc…"
        LinkState.CONNECTING -> if (waiting != null) "Waiting for Allow in OBS" else "Connecting to $pc…"
        else -> "Not connected to OBS"
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp).background(T.surface).clickable(role = Role.Button, onClickLabel = "Connect", onClick = onConnect)
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (link == LinkState.DISCONNECTED) Box(Modifier.size(8.dp).clip(CircleShape).background(T.muted))
        else androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = T.warning, strokeWidth = 2.dp)
        Text(text, style = Type.small.copy(color = T.text2), modifier = Modifier.weight(1f))
        if (link == LinkState.DISCONNECTED) Text("Connect", style = Type.small.copy(fontWeight = FontWeight.SemiBold, color = T.primary))
    }
}
