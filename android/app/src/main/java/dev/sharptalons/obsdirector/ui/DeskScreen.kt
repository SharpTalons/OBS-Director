package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.outlined.Done
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.ContentCut
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.DeskMessage
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Each sender keeps one colour for their name, as in a group chat. */
private val nameInks = listOf(Tints.blue.ink, Tints.amber.ink, Tints.ok.ink, Tints.rec.ink, Tints.purple.ink, Tints.teal.ink, Tints.orange.ink)
private fun nameInk(name: String) = nameInks[(name.hashCode() and 0x7fffffff) % nameInks.size]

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
 * The desk chat: a group chat with the OBS desk and every phone and browser connected, laid out
 * like a messaging app. Others on the left with their name, this phone's on the right with ticks:
 * a clock while sending, grey ticks when OBS has it, blue when the desk has seen it.
 * Enter starts a new line; Ctrl+Enter (on a keyboard) or the send button sends.
 */
@Composable
fun DeskScreen(modifier: Modifier) {
    val msgs by Director.desk.collectAsState()
    val link by Director.link.collectAsState()
    val connected = link == LinkState.CONNECTED
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val list = rememberLazyListState()
    val recordings by ClipStore.recordings.collectAsState()
    var voiceSays by remember { mutableStateOf("") }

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
    var info by remember { mutableStateOf<String?>(null) }
    info?.let { id -> msgs.firstOrNull { it.id == id }?.let { MessageInfo(it) { info = null } } }
    // newest at the bottom; follow new messages
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) list.animateScrollToItem(0) }

    val send = { if (connected && draft.text.isNotBlank()) { Director.sendDesk(draft.text); draft = TextFieldValue("") } }

    // no big title: the bottom bar names the page; a screen reader hears it as the pane's title
    Column(modifier.background(T.ground).semantics { paneTitle = "Desk" }) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (msgs.isEmpty()) {
                Text("No messages yet. Write to the volunteers at the OBS desk; everyone connected sees it.",
                    style = Type.body.copy(color = T.muted), modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            // reverse layout keeps the newest message at the bottom, like a chat
            LazyColumn(Modifier.fillMaxWidth(), state = list, reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // the chat, with this phone's clips in it where they were made, newest first
                val rows = timeline(msgs, recordings).asReversed()
                items(rows.size, key = { rows[it].key }) { i ->
                    val row = rows[i]
                    val older = rows.getOrNull(i + 1)?.let { (it as? DeskRow.Msg)?.m }
                    val olderAt = rows.getOrNull(i + 1)?.at
                    Column {
                        if (olderAt == null || dayLabel(olderAt) != dayLabel(row.at)) DayChip(dayLabel(row.at))
                        if (row is DeskRow.ClipMark) { ClipLine(row.r, row.c); return@Column }
                        val m = (row as DeskRow.Msg).m
                        when (m.kind) {
                            "alert" -> AlertCard(m)
                            "note" -> NoteChip(m)
                            else -> Bubble(m, showName = !m.mine && (older == null || older.kind != "message" || older.from != m.from || older.mine || dayLabel(older.at) != dayLabel(m.at)), onInfo = { info = m.id })
                        }
                    }
                }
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
        // the bar at the bottom: the message box with its mic, and send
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
                  onStatus = { voiceSays = it }, label = "Hold to speak a message", done = "Your message is in the box. Check it, then send.", outlined = false)
            }
            val canSend = connected && draft.text.isNotBlank()
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(if (canSend) T.primary else T.raised)
                .clickable(enabled = canSend, role = Role.Button) { send() }.semantics { contentDescription = "Send" },
                contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.Send, null, tint = if (canSend) T.onPrimary else T.muted, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun DayChip(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(text, style = Type.small.copy(color = T.text2),
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(T.surface).padding(horizontal = 12.dp, vertical = 4.dp))
    }
}

@Composable
private fun Bubble(m: DeskMessage, showName: Boolean, onInfo: () -> Unit = {}) {
    val time = clockText(m.at)
    val failed = m.state == "failed"
    Row(Modifier.fillMaxWidth().padding(top = if (showName) 6.dp else 0.dp), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
        if (m.mine) Spacer(Modifier.width(48.dp))
        Column(
            Modifier.widthIn(max = 320.dp)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = if (m.mine) 24.dp else 6.dp, bottomEnd = if (m.mine) 6.dp else 24.dp))
                .background(if (m.mine) T.chatOut else T.chatIn)
                .then(if (failed) Modifier.clickable(role = Role.Button) { Director.retryDesk(m.id) }
                    else if (m.mine) Modifier.combinedClickable(onClickLabel = null, onLongClickLabel = "Message info", onLongClick = onInfo, onClick = {})
                    else Modifier)
                .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 8.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = (if (m.mine) "You" else m.from) + ", " + time + ": " + m.text + when (m.state.takeIf { m.mine }) {
                        "sending" -> ". Sent, not at the desk yet"; "seen" -> ". Seen"; "failed" -> ". Not sent, tap to try again"; "sent" -> ". Delivered to the desk"; else -> ""
                    }
                },
        ) {
            if (showName) Text(m.from.ifBlank { "Someone" }, style = Type.support.copy(fontWeight = FontWeight.Bold, color = if (m.fromDesk) Tints.ok.ink else nameInk(m.from)))
            Text(m.text, style = Type.bodyLarge.copy(lineHeight = 21.sp, color = if (m.mine) T.onPrimaryContainer else T.text))
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (failed) Text("Not sent · tap to try again  ", style = Type.tiny.copy(color = T.negative))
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
}

/** An alert, on this phone only: centred like a chat's system message, with its actions. */
@Composable
private fun AlertCard(m: DeskMessage) {
    // Material You: a severe alert in the error container's red, others in amber
    val tint = if (m.severe) Tint(T.errorContainer, T.onErrorContainer) else Tints.amber
    val time = clockText(m.at)
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tint.bg).padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Alert at $time: ${m.from} ${m.text}" },
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = tint.ink, modifier = Modifier.size(22.dp))
                Text(m.from, style = Type.row.copy(fontWeight = FontWeight.Bold, color = if (m.severe) tint.ink else T.text), modifier = Modifier.weight(1f))
                Text(time, style = Type.tiny.copy(color = tint.ink))
            }
            Text(m.text, style = Type.body.copy(color = tint.ink))
            if (m.deskText != null || m.offerStart) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (m.offerStart && Director.canControl.collectAsState().value) PrimaryButton("Start recording") { Director.recordStart() }
                m.deskText?.let { t -> OutlineButton("Tell the desk") { Director.sendDesk(t) } }
            }
        }
    }
}

/** A connection note: a small centred line, like a chat's "joined" message. */
@Composable
private fun NoteChip(m: DeskMessage) {
    val time = clockText(m.at)
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Text("$time  ${m.text}", style = Type.small.copy(color = T.text2),
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(T.surface).padding(horizontal = 12.dp, vertical = 5.dp))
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

/** A clip in the chat, a small centred line: when, which clip and its note. Tap to play it. */
@Composable
private fun ClipLine(r: Recording, c: Clip) {
    val playback by dev.sharptalons.obsdirector.audio.ClipPlayer.playback.collectAsState()
    val key = clipKey(r, c)
    val playing = playback.playing && playback.key == key
    // when the clip starts: the time of day for a session clip
    val time = if (r.session) clockAt(r, c.startMs).take(5) else clockText(c.createdAt)
    val text = listOf(time, c.shortName(), c.note.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClickLabel = if (playing) "Stop" else "Play") { if (playing) dev.sharptalons.obsdirector.audio.ClipPlayer.stop() else playClip(r, c, key) }
            .semantics(mergeDescendants = true) { contentDescription = "Clip at $time: ${c.shortName()}" + (c.note.trim().ifEmpty { null }?.let { ", $it" } ?: "") },
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, T.outlineVariant, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(if (playing) Icons.Outlined.Stop else Icons.Outlined.ContentCut, null, tint = T.primary, modifier = Modifier.size(16.dp))
                Text(text, style = Type.small.copy(color = T.text2), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 280.dp))
            }
        }
    }
}


/** The ticks' colours: a neutral grey, and a bright sky blue that stands out from it on the blue bubble. */
private val TickGrey = androidx.compose.ui.graphics.Color(0xFF98A0AA)
private val TickBlue = androidx.compose.ui.graphics.Color(0xFF3FD8FF)

/** Message info: who has seen one of your messages and when, and when it reached the desk. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MessageInfo(m: DeskMessage, onDismiss: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Message info", style = Type.cardTitle.copy(fontSize = 20.sp), modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
            Bubble(m, false)
            @Composable fun head(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, text: String) {
                Row(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                    Text(text, style = Type.support.copy(fontWeight = FontWeight.SemiBold, color = if (tint == TickBlue) T.primary else T.text2), modifier = Modifier.semantics { heading() })
                }
            }
            @Composable fun line(name: String, at: Long?) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = Type.body, modifier = Modifier.weight(1f))
                    if (at != null && at > 0) Text(clockText(at), style = Type.small.copy(color = T.text2))
                }
                androidx.compose.material3.HorizontalDivider(color = T.outlineVariant.copy(alpha = 0.4f))
            }
            head(Icons.Outlined.DoneAll, TickBlue, "Seen by")
            if (m.seenBy.isEmpty()) Text(if (m.state == "seen") "The OBS desk" else "Nobody yet", style = Type.body.copy(color = T.text2), modifier = Modifier.padding(vertical = 8.dp))
            m.seenBy.forEach { line(if (it.desk) "OBS desk" else it.name, it.at) }
            head(if (m.state == "sending") Icons.Outlined.Done else Icons.Outlined.DoneAll, TickGrey,
                when (m.state) { "sending" -> "Sent, not at the desk yet"; "failed" -> "Not sent"; else -> "Delivered to the desk" })
            if (m.state != "sending" && m.state != "failed") line(Director.pc.collectAsState().value?.name ?: "OBS PC", m.at)
        }
    }
}
