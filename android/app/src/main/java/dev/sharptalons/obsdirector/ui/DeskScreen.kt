package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.DeskMessage
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Recording
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/** Each sender keeps one colour for their name, as in a group chat, the same everywhere the name shows. */
private val nameInks = listOf(Tints.blue.ink, Tints.amber.ink, Tints.ok.ink, Tints.rec.ink, Tints.purple.ink, Tints.teal.ink, Tints.orange.ink)
private val nameBgs = listOf(Tints.blue.bg, Tints.amber.bg, Tints.ok.bg, Tints.rec.bg, Tints.purple.bg, Tints.teal.bg, Tints.orange.bg)
internal fun nameInk(name: String) = nameInks[nameInkIndex(name) % nameInks.size]

/** Same sender within this long: no repeated name over the bubble. */
private const val SAME_RUN_MS = 5 * 60_000L

private fun dayLabel(at: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance()
    val sameYear = c.get(Calendar.YEAR) == today.get(Calendar.YEAR)
    val d = today.get(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && d == 0 -> "Today"
        sameYear && d == 1 -> "Yesterday"
        else -> SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(at))
    }
}

/**
 * The desk chat (0.30, Q): a group chat with the OBS desk and every phone and browser connected. A head with the
 * initials of who is in the chat; others on the left with their coloured name, this phone's on the right with ticks
 * (a clock while sending, grey ticks when OBS has it, blue when the desk has seen it); events as quiet centred lines;
 * alerts as amber cards with their actions; runs of marked clips folded into one line. Enter starts a new line;
 * Ctrl+Enter (on a keyboard) or Send sends. [onOpenStream] opens Stream and PC at a group.
 */
@Composable
fun DeskScreen(modifier: Modifier, onOpenStream: (String?) -> Unit = {}) {
    val msgs by Director.desk.collectAsState()
    val link by Director.link.collectAsState()
    val pc by Director.pc.collectAsState()
    val connected = link == LinkState.CONNECTED
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val recordings by ClipStore.recordings.collectAsState()
    var voiceSays by remember { mutableStateOf("") }
    // how many were unread as the chat opened, for the unread line (opening clears the count)
    val unreadAtOpen = remember { Director.deskUnreadCount.value }

    // open only while it's on screen: with the app in the background, nobody is reading it
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) Director.setDeskOpen(true)
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) Director.setDeskOpen(false)
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) Director.setDeskOpen(true)
        onDispose { lifecycle.removeObserver(obs); Director.setDeskOpen(false) }
    }
    // hold one of your messages: who has seen it, like a messaging app's message info
    var info by rememberSaveable { mutableStateOf<String?>(null) }
    info?.let { id -> msgs.firstOrNull { it.id == id }?.let { MessageInfo(it) { info = null } } }

    // newest at the bottom: follow new messages while at the bottom (or after sending); scrolled up, a key counts them instead
    val atBottom by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 40 } }
    // whether the person keeps to the newest: only their own scrolling changes it (a new row arriving shifts the list
    // under the old one, which mustn't count as scrolling up)
    var follow by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to atBottom }.collect { (moving, bottom) -> if (moving || bottom) follow = bottom }
    }
    var newBelow by remember { mutableIntStateOf(0) }
    var seenCount by remember { mutableIntStateOf(msgs.size) }
    LaunchedEffect(msgs.size) {
        val added = msgs.drop(seenCount.coerceAtMost(msgs.size))
        seenCount = msgs.size
        if (added.isEmpty()) return@LaunchedEffect
        if (follow || added.any { it.mine }) { newBelow = 0; follow = true; list.animateScrollToItem(0) }
        else newBelow += added.count { !it.mine && it.kind != "note" }
    }
    LaunchedEffect(atBottom) { if (atBottom) newBelow = 0 }

    // words still coming from a hold on the mic: Send waits for them (at most 1.5 s), then sends the whole message
    val voiceHold = remember { VoiceHold() }
    var sendWaiting by remember { mutableStateOf(false) }
    val sendNow = { if (connected && draft.text.isNotBlank()) { Director.sendDesk(draft.text); draft = TextFieldValue("") } }
    val send: () -> Unit = {
        if (!voiceHold.finishing) sendNow()
        else if (!sendWaiting) { sendWaiting = true; scope.launch { voiceHold.words(); sendWaiting = false; sendNow() } }
    }
    var openRuns by rememberSaveable { mutableStateOf(listOf<String>()) }

    Column(modifier.background(T.ground).semantics { paneTitle = "Desk" }) {
        DeskHead(msgs, connected, pc?.name)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (msgs.isEmpty()) {
                Text("No messages yet. Write to the volunteers at the OBS desk; everyone connected sees it.",
                    style = Type.body.copy(color = T.muted), modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            // the chat, with this phone's clips in it where they were made; runs of clips next to each other fold
            val rows = timeline(msgs, recordings)
            val folded = foldMarks(rows, { it is DeskRow.ClipMark }, { it.key }, openRuns.toSet())
            // the unread line goes above the first of those unread when the chat opened
            val firstUnread = if (unreadAtOpen <= 0) null else rows.filter { it is DeskRow.Msg && !it.m.mine && it.m.kind != "note" }
                .takeLast(unreadAtOpen).firstOrNull()?.key
            val shown = folded.asReversed()
            // reverse layout keeps the newest message at the bottom, like a chat
            LazyColumn(Modifier.fillMaxWidth(), state = list, reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(shown.size, key = { i -> when (val f = shown[i]) { is Folded.One -> f.item.key; is Folded.Run -> "run:" + f.key } }) { i ->
                    val f = shown[i]
                    val olderAt = shown.getOrNull(i + 1)?.let { atOf(it) }
                    val at = atOf(f)
                    Column {
                        if (olderAt == null || dayLabel(olderAt) != dayLabel(at)) DayChip(dayLabel(at))
                        when (f) {
                            is Folded.Run -> RunLine(f.count) { openRuns = openRuns + f.key }
                            is Folded.One -> {
                                val row = f.item
                                if (row.key == firstUnread) UnreadLine(unreadAtOpen)
                                if (row is DeskRow.ClipMark) { ClipLine(row.r, row.c); return@Column }
                                val m = (row as DeskRow.Msg).m
                                val older = (shown.getOrNull(i + 1) as? Folded.One)?.item?.let { (it as? DeskRow.Msg)?.m }
                                when (m.kind) {
                                    "alert" -> AlertCard(m, onOpenStream)
                                    "note" -> NoteChip(m)
                                    else -> Bubble(m, showName = !m.mine && (older == null || older.kind != "message" || older.from != m.from || older.mine ||
                                        m.at - older.at > SAME_RUN_MS || dayLabel(older.at) != dayLabel(m.at)), onInfo = { info = m.id })
                                }
                            }
                        }
                    }
                }
            }
            // scrolled up while new messages came: one key brings the newest back
            if (newBelow > 0 && !follow) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).heightIn(min = 48.dp).clip(CircleShape)
                .background(T.primary).clickable(role = Role.Button) { scope.launch { list.animateScrollToItem(0) }; newBelow = 0 }
                .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.KeyboardArrowDown, null, tint = T.onPrimary, modifier = Modifier.size(20.dp))
                // counts alerts too, so it says "new", not "messages"
                Text("$newBelow new", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimary))
            }
        }
        // A screen reader reads out each new message from someone else while the chat is open, as
        // the browser version's chat log does. Messages already there when the chat opened aren't read.
        val firstSeen = remember { msgs.lastOrNull()?.id }
        val latestIn = msgs.lastOrNull { !it.mine && it.kind == "message" }
        val announceIn = latestIn?.takeIf { m -> firstSeen == null || msgs.indexOfFirst { it.id == m.id } > msgs.indexOfFirst { it.id == firstSeen } }
        Box(Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = announceIn?.let { "${it.from}: ${it.text}" } ?: ""
        })
        if (voiceSays.isNotEmpty()) Text(voiceSays, style = Type.small, modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite })
        // the bar at the bottom: the message box with its mic, and Send (bright only with words in the box)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(T.raised).padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
              Box(Modifier.weight(1f).padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.text.isEmpty()) Text(if (connected) "Message the desk" else "Not connected", style = Type.bodyLarge.copy(color = T.text2))
                BasicTextField(
                    draft, { draft = TextFieldValue(it.text.take(1000), it.selection, it.composition) },
                    enabled = connected,
                    textStyle = Type.bodyLarge.copy(color = T.text),
                    cursorBrush = SolidColor(T.accent),
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Message" }
                        // Enter is a new line; Ctrl+Enter on a keyboard sends
                        .onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && e.isCtrlPressed) { send(); true } else false
                        },
                )
              }
              // hold to speak a message; it lands in the box to check before sending
              if (connected) VoiceButton(onText = { t -> val now = draft.text; draft = TextFieldValue(if (now.isBlank()) t else "$now $t", androidx.compose.ui.text.TextRange((if (now.isBlank()) t else "$now $t").length)) },
                  onStatus = { voiceSays = it }, label = "Hold to speak a message", done = "Your message is in the box. Check it, then send.", outlined = false,
                  voiceHold = voiceHold)
            }
            val canSend = connected && (draft.text.isNotBlank() || voiceHold.finishing) && !sendWaiting
            Box(Modifier.size(56.dp).clip(CircleShape).background(if (canSend) T.primary else T.raised)
                .clickable(enabled = canSend, role = Role.Button) { send() }.semantics { contentDescription = if (sendWaiting) "Sending when your words have come" else "Send" },
                contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.Send, null, tint = if (canSend) T.onPrimary else T.muted, modifier = Modifier.size(22.dp))
            }
        }
    }
}

private fun atOf(f: Folded<DeskRow>): Long = when (f) { is Folded.One -> f.item.at; is Folded.Run -> f.hidden.last().at }

/**
 * The head: the initials of who is in this chat, overlapping (each in their name's colour), "The desk" and one line. The
 * app isn't told who is connected right now, so the initials are those who have written here, and the line says only
 * what it knows.
 */
@Composable
private fun DeskHead(msgs: List<DeskMessage>, connected: Boolean, pcName: String?) {
    val people = msgs.filter { it.kind == "message" && !it.mine }.map { if (it.fromDesk) "OBS desk" else it.from.ifBlank { "Someone" } }.distinct().takeLast(4)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (people.isNotEmpty()) Box(Modifier.size(width = (28 + 20 * (people.size - 1)).dp, height = 32.dp).clearAndSetSemantics { }) {
            people.forEachIndexed { i, n ->
                val k = nameInkIndex(n) % nameInks.size
                Box(Modifier.padding(start = (20 * i).dp).size(32.dp).clip(CircleShape).background(T.ground).padding(2.dp).clip(CircleShape).background(nameBgs[k]),
                    contentAlignment = Alignment.Center) {
                    Text(initialOf(n), style = Type.body.copy(fontSize = fixedSp(14), fontWeight = FontWeight.Bold, color = nameInks[k]))
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text("The desk", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
            Text(if (connected) "Everyone connected to ${pcName ?: "the PC"} sees it" else "Not connected · messages send once connected",
                style = Type.small.copy(color = T.text2), maxLines = 2)
        }
    }
}

@Composable
private fun DayChip(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(text, style = Type.small.copy(color = T.text2), modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
    }
}

/** Where the messages unread when the chat opened begin. */
@Composable
private fun UnreadLine(n: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(T.primary))
        Text(if (n == 1) "1 unread" else "$n unread", style = Type.small.copy(color = T.primary, fontWeight = FontWeight.SemiBold))
        Box(Modifier.weight(1f).height(1.dp).background(T.primary))
    }
}

/** A run of marked clips, folded: "4 clips marked · Show". The newest of the run shows under it. */
@Composable
private fun RunLine(count: Int, onShow: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClickLabel = "Show the $count clips") { onShow() }
            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$count clips marked · ", style = Type.small.copy(color = T.text2))
            Text("Show", style = Type.small.copy(color = T.primary, fontWeight = FontWeight.SemiBold))
        }
    }
}

@Composable
private fun Bubble(m: DeskMessage, showName: Boolean, onInfo: () -> Unit = {}) {
    val time = clockText(m.at)
    val failed = m.state == "failed"
    Column(Modifier.fillMaxWidth().padding(top = if (showName) 6.dp else 0.dp), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
        if (m.mine) Spacer(Modifier.width(48.dp))
        Column(
            Modifier.widthIn(max = 320.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (m.mine) 20.dp else 6.dp, bottomEnd = if (m.mine) 6.dp else 20.dp))
                .background(if (m.mine) T.chatOut else T.chatIn)
                .then(if (failed) Modifier.clickable(role = Role.Button, onClickLabel = "Try again") { Director.retryDesk(m.id) }
                    else if (m.mine) Modifier.combinedClickable(onClickLabel = null, onLongClickLabel = "Message info", onLongClick = onInfo, onClick = {})
                    else Modifier)
                .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = (if (m.mine) "You" else m.from) + ", " + time + ": " + m.text + when (m.state.takeIf { m.mine }) {
                        "sending" -> ". Sent, not at the desk yet"; "seen" -> ". Seen"; "failed" -> ". Not sent, tap to try again"; "sent" -> ". Delivered to the desk"; else -> ""
                    }
                },
        ) {
            if (showName) Text(m.from.ifBlank { "Someone" }, style = Type.support.copy(fontWeight = FontWeight.Bold, color = if (m.fromDesk) Tints.ok.ink else nameInk(m.from)))
            Text(m.text, style = Type.bodyLarge.copy(lineHeight = 21.sp, color = if (m.mine) T.onPrimaryContainer else T.text))
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                // a message that takes a moment says what it is waiting for, instead of a silent clock
                if (m.mine && m.state == "sending") {
                    @Suppress("UNUSED_VARIABLE") val tick = rememberTicker(500)
                    val pcName = Director.pc.collectAsState().value?.name ?: "the PC"
                    if (System.currentTimeMillis() - m.at > 1500) Text("Waiting for $pcName…  ", style = Type.tiny.copy(color = T.chatOutMuted))
                }
                Text(time, style = Type.tiny.copy(color = if (m.mine) T.chatOutMuted else T.muted))
                if (m.mine) {
                    Spacer(Modifier.width(4.dp))
                    // like a messaging app: one grey tick on its way, two grey at the desk, two blue once someone has looked
                    val (icon, tint) = when (m.state) {
                        "sending" -> Icons.Outlined.Done to TickGrey
                        "failed" -> Icons.Outlined.ErrorOutline to T.negative
                        "seen" -> Icons.Outlined.DoneAll to TickBlue
                        else -> Icons.Outlined.DoneAll to TickGrey
                    }
                    Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (!m.mine) Spacer(Modifier.width(48.dp))
      }
      // not sent: a red line under the bubble; a tap on it (or the bubble) tries again
      if (failed) Text("Not sent · tap to try again", style = Type.small.copy(color = T.negative, fontWeight = FontWeight.Medium),
          modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Try again") { Director.retryDesk(m.id) }
              .padding(horizontal = 8.dp).wrapContentHeight())
    }
}

/** An alert, on this phone only: an amber card (red when severe) with its real actions: Tell the desk, Stream and PC, Start recording. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlertCard(m: DeskMessage, onOpenStream: (String?) -> Unit) {
    val tint = if (m.severe) Tint(T.errorContainer, T.onErrorContainer) else Tints.amber
    val time = clockText(m.at)
    val group = alertGroup(m.id)
    val canControl by Director.canControl.collectAsState()
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(20.dp)).background(tint.bg).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "Alert at $time: ${m.from} ${m.text}" },
            verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.ErrorOutline, null, tint = tint.ink, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(m.from, style = Type.row.copy(fontWeight = FontWeight.Bold, color = tint.ink))
                Text(m.text, style = Type.body.copy(color = tint.ink))
            }
            Text(time, style = Type.tiny.copy(color = tint.ink))
        }
        val offerStart = m.offerStart && canControl
        if (m.deskText != null || offerStart || group != null) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            m.deskText?.let { t -> AlertKey("Tell the desk", bright = true, tint) { Director.sendDesk(t) } }
            if (group != null) AlertKey("Stream and PC", bright = m.deskText == null, tint) { onOpenStream(group) }
            if (offerStart) AlertKey("Start recording", bright = m.deskText == null && group == null, tint) { Director.recordStart() }
        }
    }
}

@Composable
private fun AlertKey(label: String, bright: Boolean, tint: Tint, onClick: () -> Unit) {
    Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (bright) tint.bg else tint.ink),
        modifier = Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (bright) tint.ink else tint.ink.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp).wrapContentHeight())
}

/** An event (connected, recording started): one quiet centred line. */
@Composable
private fun NoteChip(m: DeskMessage) {
    val time = clockText(m.at)
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Text("$time  ${m.text}", style = Type.small.copy(color = T.text2), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

/** A row of the desk timeline: a message, or one of this phone's clips where it was made. */
private sealed class DeskRow(val at: Long, val key: String) {
    class Msg(val m: DeskMessage) : DeskRow(m.at, m.id)
    class ClipMark(val r: Recording, val c: Clip) : DeskRow(c.createdAt, "clip:${r.file}:${c.id}")
}

/**
 * The messages, oldest first, with this phone's clips put in where they were made: only clips since
 * the first message the chat holds, so an empty chat doesn't fill up with old clips.
 */
private fun timeline(msgs: List<DeskMessage>, recordings: List<Recording>): List<DeskRow> {
    val from = msgs.minOfOrNull { it.at } ?: return emptyList()
    val clips = recordings.flatMap { r -> r.clips.filter { it.createdAt >= from }.map { DeskRow.ClipMark(r, it) } }
    return (msgs.map { DeskRow.Msg(it) } + clips).sortedBy { it.at }
}

/** A marked clip in the chat: one compact row with Play, its name, when and how long. Never spread across the width. */
@Composable
private fun ClipLine(r: Recording, c: Clip) {
    val playback by dev.sharptalons.obsdirector.audio.ClipPlayer.playback.collectAsState()
    val key = clipKey(r, c)
    val playing = playback.playing && playback.key == key
    // the time it was marked: the clip stands there in the chat (a long clip started much earlier)
    val time = clockText(c.createdAt)
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 320.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(T.surface)
            .clickable(role = Role.Button, onClickLabel = if (playing) "Stop" else "Play") { if (playing) dev.sharptalons.obsdirector.audio.ClipPlayer.stop() else playClip(r, c, key) }
            .semantics(mergeDescendants = true) { contentDescription = "Clip at $time: ${c.shortName()}, ${clipLength(c.keptMs)}" }
            .padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(T.raised), contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, tint = T.text, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(c.shortName(), style = Type.body.copy(fontWeight = FontWeight.Medium))
                Text(listOfNotNull(time, clipLength(c.keptMs), c.pc.ifBlank { null }).joinToString(" · "), style = Type.small.copy(color = T.text2))
            }
        }
    }
}

/** The ticks' colours: a neutral grey, and a bright sky blue that stands out from it on the blue bubble. */
private val TickGrey = androidx.compose.ui.graphics.Color(0xFF98A0AA)
private val TickBlue = androidx.compose.ui.graphics.Color(0xFF3FD8FF)

/** Message info, as a sheet: who has seen one of your messages and when, and when it reached the desk. */
@Composable
private fun MessageInfo(m: DeskMessage, onDismiss: () -> Unit) {
    val pcName = Director.pc.collectAsState().value?.name ?: "OBS PC"
    BoxSheet("Message info", clockText(m.at), onClose = onDismiss, closeName = "Close Message info") {
        Bubble(m, false)
        @Composable fun head(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, text: String) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                Text(text, style = Type.support.copy(fontWeight = FontWeight.SemiBold, color = if (tint == TickBlue) T.primary else T.text2), modifier = Modifier.semantics { heading() })
            }
        }
        @Composable fun line(name: String, at: Long?) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = Type.body, modifier = Modifier.weight(1f))
                if (at != null && at > 0) Text(clockText(at), style = Type.small.copy(color = T.text2))
            }
        }
        head(Icons.Outlined.DoneAll, TickBlue, "Seen by")
        if (m.seenBy.isEmpty()) Text(if (m.state == "seen") "The OBS desk" else "Nobody yet", style = Type.body.copy(color = T.text2))
        m.seenBy.forEach { line(if (it.desk) "OBS desk" else it.name, it.at) }
        head(if (m.state == "sending") Icons.Outlined.Done else Icons.Outlined.DoneAll, TickGrey,
            when (m.state) { "sending" -> "Sent, not at the desk yet"; "failed" -> "Not sent"; else -> "Delivered to the desk" })
        if (m.state != "sending" && m.state != "failed") line(pcName, m.at)
    }
}
