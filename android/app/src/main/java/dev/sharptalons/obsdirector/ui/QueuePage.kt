package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAddCheck
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.WorkBrain
import dev.sharptalons.obsdirector.core.Reorder
import dev.sharptalons.obsdirector.core.QueueOrder
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Director
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Task
import dev.sharptalons.obsdirector.core.VideoSizes
import dev.sharptalons.obsdirector.core.Work
import dev.sharptalons.obsdirector.core.WorkKey
import dev.sharptalons.obsdirector.core.WorkKind
import dev.sharptalons.obsdirector.core.WorkQueue
import dev.sharptalons.obsdirector.core.WorkState
import dev.sharptalons.obsdirector.core.isNow

/*
 * The Queue page: everything being worked on, in sections. What it shows comes from [Work]; its keys do only what the app
 * already does elsewhere.
 */

internal const val QUEUE_EMPTY = "Nothing is running. Extracting, syncing and captions show up here."

/** What the page's keys do. */
internal class QueueActs(
    val again: (Task) -> Unit = {},
    val generate: (Task) -> Unit = {},
    val next: (Task) -> Unit = {},
    val cancel: (Task) -> Unit = {},
    val clear: () -> Unit = {},
    val connect: () -> Unit = {},
    val freeSpace: () -> Unit = {},
    val settings: () -> Unit = {},
    val tryRoom: (Long) -> Unit = {},
    val dismiss: (List<Task>) -> Unit = {},
)

/** What a task's row has beyond the task: its clip to open, and what the video queue always had. */
internal class QueueExtra(val open: (() -> Unit)? = null, val warning: String? = null, val later: String? = null,
                          val ready: (() -> Unit)? = null, val readyName: String = "Download when ready")

/** The page with the app's own state and ways. [clipOf] opens a clip this phone has; [onWhenReady]: the controller's download. */
@Composable
internal fun QueueScreen(modifier: Modifier, openClip: (Task) -> (() -> Unit)?, onWhenReady: ((String, String) -> Unit)?, onVideos: () -> Unit,
                         onBack: () -> Unit) {
    // only while the page is in front is anything worked out for it
    val view by Work.view.collectAsStateWithLifecycle()
    val link by Director.link.collectAsState()
    val listed by Booth.listed.collectAsState()
    val canOrder by Booth.canOrder.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val jobs by Booth.jobs.collectAsState()
    val wanted by PhoneVideos.wanted.collectAsState()
    val context = LocalContext.current
    var connect by rememberSaveable { mutableStateOf(false) }
    var captions by rememberSaveable { mutableStateOf(false) }
    var files by rememberSaveable { mutableStateOf(false) }
    if (connect) ConnectSheet(onDismiss = { connect = false })
    if (captions) CaptionSetupSheet { captions = false }
    if (files) {
        androidx.activity.compose.BackHandler { files = false }
        Box(modifier) { FilesPage(onBack = { files = false }, onOpen = { if (it == "videos") onVideos() else files = false }) }
        return
    }
    androidx.activity.compose.BackHandler(onBack = onBack)
    val acts = QueueActs(again = Work::again, generate = Work::generateNow, next = Work::doNext, cancel = Work::cancel, clear = Work::clearDone,
        connect = { connect = true }, freeSpace = { files = true }, settings = { captions = true }, tryRoom = { tryRoom(context, it) }, dismiss = Work::dismiss)
    val (movable, note) = QueueOrder.may(link == LinkState.CONNECTED && listed, canOrder, controller)
    QueuePage(view, acts, modifier, onBack, PcList(jobs, Work.order, movable, note)) { t ->
        val job = jobs.firstOrNull { it.id == t.job }
        val video = t.kind == WorkKind.EXTRACT || t.kind == WorkKind.SEND
        val wish = if (video) wanted["${t.file}|${t.clipId}"] else null
        val ready = onWhenReady != null && video && job != null && job.kind.isEmpty() && job.state != "cancelled" && job.state != "failed" &&
            t.state != WorkState.DONE && (t.units > 0 || openClip(t) != null)
        QueueExtra(
            open = openClip(t),
            warning = job?.takeIf { it.done }?.let { missingNow(it) },
            later = wish?.takeIf { t.cause != dev.sharptalons.obsdirector.core.Cause.ROOM }
                ?.let { "Downloads when ready · " + VideoSizes.label(VideoSizes.effective(it.asked, job?.video)) },
            ready = if (ready) ({ onBack(); onWhenReady!!(t.file, t.clipId) }) else null,
            readyName = if (wish != null) "Change the size it downloads in when ready" else "Download when ready",
        )
    }
}

private val SECTIONS = listOf(WorkState.NEEDS_YOU to "Needs you", WorkState.WORKING to "Working now", WorkState.WAITING to "Waiting",
    WorkState.STOPPED to "Skipped or stopped")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QueuePage(view: Work.View, acts: QueueActs, modifier: Modifier = Modifier, onBack: () -> Unit = {},
                       pc: PcList? = null, extra: @Composable (Task) -> QueueExtra = { QueueExtra() }) {
    var opened by rememberSaveable { mutableStateOf(listOf<String>()) }
    var doneOpen by rememberSaveable { mutableStateOf(false) }
    // the PC's list under its one shared reason stands open until folded
    var pcFolded by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val pcRows = rememberPcRows(list)
    val held = pc?.reorder?.held?.collectAsState()?.value ?: Reorder.Held()
    val tasks = view.tasks
    val done = WorkQueue.section(tasks, WorkState.DONE)
    val again = tasks.filter { it.state == WorkState.NEEDS_YOU && it.action == WorkKey.TRY_AGAIN }
    Column(modifier.fillMaxSize().semantics { paneTitle = "Queue" }) {
        Box(Modifier.padding(horizontal = 8.dp)) { PageHead("Queue", onBack) }
        LazyColumn(Modifier.fillMaxSize().testTag("queueList"), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tasks.isNotEmpty()) item("top") {
                Text(WorkQueue.headline(tasks), style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(horizontal = 4.dp))
            }
            if (again.size >= 2) item("all") {
                QueueKey("Try all again", "Try all again, only the ${again.size} that can be tried") { again.forEach(acts.again) }
            }
            if (tasks.size == done.size) item("empty") {
                Text(QUEUE_EMPTY, style = Type.body.copy(color = T.text2), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(T.surface).padding(18.dp))
            }
            for ((state, title) in SECTIONS) {
                val all = WorkQueue.section(tasks, state)
                if (all.isEmpty()) continue
                item("head-$state") { SectionHead(title, all.filter(WorkBrain::dismissable), acts, Modifier.animateItem()) }
                // the PC's waiting videos stand together, in the order it takes them
                val (onPc, others) = if (state == WorkState.WAITING) all.partition(WorkQueue::queuedOnPc) else emptyList<Task>() to all
                if (onPc.isNotEmpty()) {
                    val rows = pcRows.arrange(pc, onPc, held)
                    item("pc-head") { SmallHead("On the PC", Modifier.animateItem()) }
                    val cause = rows.first().cause?.takeIf { c -> rows.size >= 2 && rows.all { it.cause == c } }
                    val shared = cause?.let { WorkQueue.fold(rows).single() }
                    if (shared != null) item("pc-cause") { CauseCard(shared, !pcFolded, acts) { pcFolded = !pcFolded } }
                    pc?.note?.let { words -> item("pc-note") { Text(words, style = Type.small.copy(color = T.text2), modifier = Modifier.padding(horizontal = 4.dp)) } }
                    if (shared == null || !pcFolded) itemsIndexed(rows, key = { _, t -> pcKey(t) }) { i, t ->
                        Box((if (pcRows.dragged == t.job) Modifier else Modifier.animateItem()).held(pcRows, t.job)) {
                            TaskRow(t, acts, extra(t), if (shared != null) WorkQueue.underCause(t, rows.all { it.dim }) else WorkQueue.inList(t.why), place = i + 1,
                                order = pcRows.actions(t), tail = if (pcRows.moves(t)) ({ PcHandle(pcRows, t, i + 1, rows.size) }) else null)
                        }
                    }
                    if (others.isNotEmpty()) item("phone-head") { SmallHead("On this phone", Modifier.animateItem()) }
                }
                items(WorkQueue.fold(others, view.freeBytes, view.keptBytes), key = { "$state-${it.key}" }) { c ->
                    Column(Modifier.animateItem(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (c.title.isEmpty()) TaskRow(c.tasks[0], acts, extra(c.tasks[0]))
                        else {
                            val open = c.key in opened
                            CauseCard(c, open, acts) { opened = if (open) opened - c.key else opened + c.key }
                            if (open) c.tasks.forEach { TaskRow(it, acts, extra(it), WorkQueue.underCause(it, c.tasks.all { x -> x.dim })) }
                        }
                    }
                }
            }
            if (done.isNotEmpty()) {
                item("head-done") {
                    FlowRow(Modifier.fillMaxWidth().animateItem(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClickLabel = if (doneOpen) "Fold" else "Open") { doneOpen = !doneOpen }
                            .semantics(mergeDescendants = true) { heading(); stateDescription = if (doneOpen) "Open" else "Folded" }.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Done · ${done.size}", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.text2))
                            Icon(if (doneOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = T.text2)
                        }
                        QueueKey("Clear", "Clear the done lines") { acts.clear() }
                    }
                }
                if (doneOpen) items(done, key = { "done-${it.id}" }) { t -> Box(Modifier.animateItem()) { TaskRow(t, acts, extra(t)) } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionHead(title: String, hideable: List<Task>, acts: QueueActs, modifier: Modifier) =
    FlowRow(modifier.fillMaxWidth().padding(top = if (hideable.size >= 2) 0.dp else 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically) {
        SmallHead(title, Modifier)
        if (hideable.size >= 2) QueueKey("Dismiss all", "Dismiss all in $title") { acts.dismiss(hideable) }
    }

@Composable
private fun SmallHead(title: String, modifier: Modifier) =
    Text(title, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.text2), modifier = modifier.padding(start = 4.dp).semantics { heading() })

/** A text key, 48 dp to touch; [said] is what TalkBack hears in its place. */
@Composable
private fun QueueKey(label: String, said: String?, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
        .then(if (said != null) Modifier.semantics { contentDescription = said } else Modifier).padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center) {
        Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
            modifier = if (said != null) Modifier.clearAndSetSemantics { } else Modifier)
    }
}

/** A row of keys moved up into the space their 48 dp targets would leave above their words. */
private fun Modifier.tuckedUp(by: Dp = 10.dp) = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val up = by.roundToPx()
    layout(p.width, p.height - up) { p.place(0, -up) }
}

internal fun queuePress(t: Task, key: WorkKey, acts: QueueActs) = when (key) {
    WorkKey.TRY_AGAIN, WorkKey.DO_IT -> if (t.bytes > 0 && t.kind == WorkKind.SEND) acts.tryRoom(t.bytes) else acts.again(t)
    WorkKey.GENERATE_NOW, WorkKey.TRANSLATE_NOW -> acts.generate(t)
    WorkKey.CONNECT -> acts.connect()
    WorkKey.FREE_SPACE -> acts.freeSpace()
    WorkKey.SETTINGS -> acts.settings()
}

/** Several tasks that wait for one thing: the cause once, the key that lifts it, and the tasks under it when opened. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CauseCard(c: WorkQueue.Card, open: Boolean, acts: QueueActs, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.primaryContainer).padding(horizontal = 4.dp, vertical = 4.dp)
        .alpha(if (c.tasks.all { it.dim }) 0.75f else 1f)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClickLabel = if (open) "Fold" else "Open", onClick = onOpen)
            .semantics(mergeDescendants = true) { stateDescription = if (open) "Open" else "Folded" }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(c.title, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium, color = T.onPrimaryContainer))
                if (c.tasks.all { it.dim }) Text(c.tasks[0].why, style = Type.body.copy(color = T.onPrimaryContainer))
            }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = T.onPrimaryContainer)
        }
        c.act?.let { key ->
            // (it overlaps the title's row only as far as the key is wide)
            Box(Modifier.tuckedUp(20.dp)) { QueueKey(key.words, null) {
                // "Generate now" is for each clip that can be; the other keys do one thing for all
                if (key.isNow) c.tasks.filter { it.action?.isNow == true }.forEach(acts.generate) else queuePress(c.tasks[0], key, acts)
            } }
        }
    }
}

private fun iconOf(k: WorkKind): ImageVector = when (k) {
    WorkKind.EXTRACT -> Icons.Outlined.Movie
    WorkKind.PHONE_COPY -> Icons.Outlined.Smartphone
    WorkKind.PIECE -> Icons.Outlined.ContentCut
    WorkKind.SEND -> Icons.Outlined.FileDownload
    WorkKind.SYNC -> Icons.Outlined.Sync
    WorkKind.SAVE -> Icons.Outlined.SaveAlt
    WorkKind.LINE_UP -> Icons.Outlined.Tune
    WorkKind.WAVEFORM -> Icons.Outlined.GraphicEq
    WorkKind.CAPTIONS -> Icons.Outlined.Subtitles
    WorkKind.TRANSLATE -> Icons.Outlined.Translate
    WorkKind.DOWNLOAD -> Icons.Outlined.CloudDownload
    WorkKind.SHARE -> Icons.Outlined.Share
    WorkKind.EXPORT -> Icons.Outlined.Upload
    WorkKind.CHECK -> Icons.Outlined.Restore
    WorkKind.LIST -> Icons.AutoMirrored.Outlined.PlaylistAddCheck
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskRow(t: Task, acts: QueueActs, extra: QueueExtra, why: String = t.why, place: Int? = null,
                    order: List<Pair<String, () -> Unit>> = emptyList(), tail: (@Composable () -> Unit)? = null) {
    val tone = DayTones.of(dayHue(if (t.at > 0) t.at else System.currentTimeMillis()))
    val key = t.action
    val first = t.first && t.kind == WorkKind.CAPTIONS
    val keys = t.state != WorkState.DONE && (key != null || t.cancel || first || extra.ready != null || WorkBrain.dismissable(t))
    Column(Modifier.fillMaxWidth().testTag("task-${t.id}").clip(RoundedCornerShape(20.dp)).background(T.surface).alpha(if (t.dim) 0.6f else 1f)) {
        Row(Modifier.fillMaxWidth()) {
        Row(Modifier.weight(1f).heightIn(min = 56.dp)
            .then(if (extra.open != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open Clip info", onClick = extra.open) else Modifier)
            .semantics(mergeDescendants = true) { customActions = order.map { (words, go) -> CustomAccessibilityAction(words) { go(); true } } }
            .padding(start = 14.dp, end = if (tail != null) 4.dp else 14.dp, top = 14.dp, bottom = if (keys) 2.dp else 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tone.box), contentAlignment = Alignment.Center) {
                // in the PC's list its place stands where the kind's picture does
                if (place != null) Text("$place", style = Type.bodyLarge.copy(fontWeight = FontWeight.Bold, color = tone.bright, fontFeatureSettings = "tnum"), maxLines = 1,
                    softWrap = false, modifier = Modifier.semantics { contentDescription = "Place $place" })
                else Icon(iconOf(t.kind), null, tint = tone.bright, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(t.name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(t.words, style = Type.body.copy(color = T.text2))
                if (t.session.isNotEmpty() && t.session != t.name) Text(t.session, style = Type.small.copy(color = T.muted))
                if (t.steps.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    t.steps.forEachIndexed { i, s ->
                        val words = (if (s.done) "✓ " else "") + s.words + (s.percent?.let { " $it%" } ?: "")
                        Text((if (i > 0) "→ " else "") + words, style = Type.small.copy(color = if (s.current) T.primary else T.text2,
                            fontWeight = if (s.current) FontWeight.Bold else FontWeight.Normal),
                            modifier = Modifier.semantics { contentDescription = s.words + (s.percent?.let { " $it%" } ?: "") + if (s.done) ", done" else if (s.current) ", now" else ", next" })
                    }
                }
                val said: @Composable () -> Unit = {
                    if (why.isNotEmpty()) Text(why, style = Type.body.copy(color = if (t.state == WorkState.NEEDS_YOU) T.warning else T.text2))
                }
                // with steps, their line has the percent and the bar stands right under it
                val stepped = t.steps.isNotEmpty()
                if (!stepped) said()
                if (t.state == WorkState.WORKING) {
                    t.percent?.let { p ->
                        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp).clip(CircleShape).background(T.raised)) {
                            Box(Modifier.fillMaxWidth(p.coerceIn(0, 100) / 100f).height(3.dp).background(T.primary))
                        }
                    }
                    val words = listOfNotNull(t.percent?.takeIf { !stepped }?.let { "$it%" },
                        t.left?.let { "About ${WorkQueue.minutes(it)} left" }).joinToString(" · ")
                    if (words.isNotEmpty()) Text(words, style = Type.small.copy(color = T.text2, fontFeatureSettings = "tnum"))
                }
                if (stepped) said()
                extra.warning?.let { Text(it, style = Type.body.copy(fontWeight = FontWeight.Medium, color = T.warning)) }
                extra.later?.let { Text(it, style = Type.body.copy(color = T.primary)) }
            }
        }
        tail?.invoke()
        }
        if (keys)
            FlowRow(Modifier.fillMaxWidth().tuckedUp().padding(start = 54.dp, end = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (key != null) QueueKey(key.words, "${key.words}, ${t.name}") { queuePress(t, key, acts) }
                // a clip with no room: the room can be made from here too
                if (t.bytes > 0) QueueKey(WorkKey.FREE_SPACE.words, "${WorkKey.FREE_SPACE.words}, ${t.name}") { acts.freeSpace() }
                if (first) QueueKey("Do this next", "Do this next, ${t.name}") { acts.next(t) }
                if (t.cancel) QueueKey("Cancel", "Cancel ${t.words.replaceFirstChar { it.lowercase() }}, ${t.name}") { acts.cancel(t) }
                if (WorkBrain.dismissable(t)) QueueKey("Dismiss", "Dismiss, ${t.name}") { acts.dismiss(listOf(t)) }
                extra.ready?.let { ready ->
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = ready)
                        .semantics { contentDescription = "${extra.readyName}, ${t.name}" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.FileDownload, null, tint = T.primary)
                    }
                }
            }
    }
}
