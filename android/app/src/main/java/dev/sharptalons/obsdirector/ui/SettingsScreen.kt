package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.semantics.heading
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.ContentCut
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Director
import kotlinx.coroutines.launch
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Settings
import dev.sharptalons.obsdirector.update.Updates

/** One row in a group: a switch, a choice that opens a sheet, an action, or a plain value. */
private sealed class Row(val icon: ImageVector, val label: String) {
    class Switch(icon: ImageVector, label: String, val on: Boolean, val set: (Settings, Boolean) -> Settings) : Row(icon, label)
    class Choice(icon: ImageVector, label: String, val value: String, val options: List<String>, val pick: (Settings, String) -> Settings) : Row(icon, label)
    class Action(icon: ImageVector, label: String, val value: String, val onClick: () -> Unit) : Row(icon, label)
    class Info(icon: ImageVector, label: String, val value: String) : Row(icon, label)
}

/** A sub-screen of Settings: its row on the first screen shows [summary], what it holds now. */
private class Group(val id: String, val title: String, val icon: ImageVector, val summary: String, val rows: List<Row>)

/** The open sub-screen of Settings; the Settings tab clears it, so the tab always opens the list. */
val settingsGroup = androidx.compose.runtime.mutableStateOf<String?>(null)

private val formatLabels = mapOf("Resolve EDL" to "DaVinci Resolve", "CSV" to "Spreadsheet", "Text" to "Plain list")

private fun secs(v: String) = v.removeSuffix(" s").toFloat()

/**
 * Settings: a short list of groups, each opening its own screen. Switches flip in place; a choice
 * opens a short sheet from the bottom. Everything is saved on this phone as soon as it changes.
 */
@Composable
fun SettingsScreen(onConnect: () -> Unit) {
    val s by Prefs.settings.collectAsState()
    val link by Director.link.collectAsState()
    val pc by Director.pc.collectAsState()
    val output by Director.router.outputName.collectAsState()
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var choosingOutput by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val outputs by Director.router.available.collectAsState()
    val recordings by dev.sharptalons.obsdirector.core.ClipStore.recordings.collectAsState()
    val chosen = outputs.firstOrNull { it.key == s.outputPref }
    val playThrough = when {
        s.outputPref == "auto" -> "Automatic · $output"
        chosen != null -> chosen.label
        else -> "Not connected · $output for now"
    }
    var help by rememberSaveable { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // one file with every clip, its note and its sound, to keep somewhere safe or move to another phone
    val backupTo = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val n = dev.sharptalons.obsdirector.core.Backup.write(context, uri)
            Director.toast(if (n < 0) "Couldn't save the backup." else if (n == 1) "Backed up 1 clip." else "Backed up $n clips.")
        }
    }
    val restoreFrom = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val n = dev.sharptalons.obsdirector.core.Backup.restore(context, uri)
            Director.toast(when { n < 0 -> "That file couldn't be restored."; n == 0 -> "Nothing new: this phone has those clips already."; n == 1 -> "Restored 1 clip."; else -> "Restored $n clips." })
        }
    }
    // checked again each time Settings comes back to the front, after the person visits Android's page
    var canBubble by remember { mutableStateOf(dev.sharptalons.obsdirector.service.BubbleService.canShow(context)) }
    var batteryOk by remember { mutableStateOf(dev.sharptalons.obsdirector.core.AppLog.batteryUnrestricted(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        canBubble = dev.sharptalons.obsdirector.service.BubbleService.canShow(context)
        batteryOk = dev.sharptalons.obsdirector.core.AppLog.batteryUnrestricted(context)
        onPauseOrDispose { }
    }

    // Grouped into short sub-screens, in the order you meet them: connect, listen, clip, the show,
    // be told, the phone itself, then help. The first screen is just the groups, each with what it holds now.
    val duckLabel = { p: Int -> if (p >= 100) "100% (silent)" else "$p%" }
    val groups = listOf(
        Group("connection", "Connection", Icons.Outlined.DesktopWindows,
            if (link == LinkState.DISCONNECTED) "Not connected" else pc?.name ?: pc?.ip ?: "OBS PC", listOf(
            Row.Action(Icons.Outlined.DesktopWindows, "OBS PC",
                if (link == LinkState.DISCONNECTED) "Find PCs" else pc?.name ?: pc?.ip ?: "OBS PC", onConnect),
            Row.Action(Icons.Outlined.PhoneAndroid, "This phone in OBS", s.deviceName) { renaming = true },
        )),
        Group("listening", "Listening and picture", Icons.Outlined.Headphones, playThrough, listOf(
            Row.Action(Icons.Outlined.Headphones, "Play through", playThrough) { choosingOutput = true },
            Row.Switch(Icons.Outlined.PlayArrow, "Start listening when connected", s.autoListen) { x, v -> x.copy(autoListen = v) },
            Row.Action(Icons.AutoMirrored.Outlined.VolumeUp, "Play a test sound", "Play") { dev.sharptalons.obsdirector.audio.TestSound.play(Director.router) },
        )),
        Group("clips", "Clips and playback", Icons.Outlined.ContentCut, "Export as ${formatLabels[s.exportFormat] ?: s.exportFormat}", listOf(
            // turns the live mix down while a clip or an OBS recording's AAC plays, so it can be heard over it
            Row.Choice(Icons.Outlined.VolumeDown, "Lower the mix while playing", duckLabel(s.duckPct), listOf(80, 90, 100).map(duckLabel)) { x, v ->
                x.copy(duckPct = v.substringBefore('%').toInt())
            },
            // once a recording is synced, which clips take its clean sound (D3)
            Row.Choice(Icons.Outlined.Sync, "Use the OBS copy for", if (s.repairEveryClip) "Every clip in a synced recording" else "Only choppy clips",
                listOf("Only choppy clips", "Every clip in a synced recording")) { x, v -> x.copy(repairEveryClip = v.startsWith("Every")) },
            // "Clip 2" where it starts, "Clip 2 – Choir intro" where it ends (once the note is in)
            Row.Switch(Icons.Outlined.Bookmark, "Chapter markers in the OBS recording", s.chapters) { x, v -> x.copy(chapters = v) },
            Row.Choice(Icons.Outlined.IosShare, "Export as", formatLabels[s.exportFormat] ?: s.exportFormat, formatLabels.values.toList()) { x, v ->
                x.copy(exportFormat = formatLabels.entries.first { it.value == v }.key)
            },
        )),
        Group("show", "Recording and stream", Icons.Outlined.Timer, "Hold Stop ${if (s.holdMs == 500) "0.5 s" else "${s.holdMs / 1000} s"}", listOf(
            Row.Choice(Icons.Outlined.Timer, "Hold to stop recording", if (s.holdMs == 500) "0.5 s" else "${s.holdMs / 1000} s", listOf("0.5 s", "1 s", "2 s")) { x, v ->
                x.copy(holdMs = (secs(v) * 1000).toInt())
            },
            // each recording's AAC copy comes to this phone when it stops; the switch on Monitor changes it for one
            Row.Switch(Icons.Outlined.Sync, "Sync each recording when it stops", s.syncDefault) { x, v -> x.copy(syncDefault = v) },
        )),
        Group("alerts", "Alerts", Icons.Outlined.NotificationsNone, "Disk below ${s.diskHours} h", listOf(
            Row.Choice(Icons.Outlined.VolumeOff, "Mix goes silent for", if (s.silenceSeconds == 0) "Off" else "${s.silenceSeconds} s", listOf("Off", "10 s", "20 s", "30 s")) { x, v ->
                x.copy(silenceSeconds = if (v == "Off") 0 else secs(v).toInt())
            },
            Row.Switch(Icons.Outlined.Stop, "Someone else stops the recording", s.alertRecStop) { x, v -> x.copy(alertRecStop = v) },
            Row.Choice(Icons.Outlined.Storage, "Disk space below", "${s.diskHours} h", listOf("1 h", "2 h", "4 h")) { x, v -> x.copy(diskHours = v.removeSuffix(" h").toInt()) },
            Row.Choice(Icons.Outlined.ShowChart, "Dropped frames over", "${s.dropsPerMinute} a minute", listOf("50 a minute", "100 a minute", "500 a minute")) { x, v ->
                x.copy(dropsPerMinute = v.substringBefore(' ').toInt())
            },
            Row.Choice(Icons.Outlined.BatteryAlert, "Battery below", if (s.batteryWarn == 0) "Off" else "${s.batteryWarn}%", listOf("Off", "20%", "15%", "10%")) { x, v ->
                x.copy(batteryWarn = if (v == "Off") 0 else v.removeSuffix("%").toInt())
            },
        )),
        Group("phone", "This phone", Icons.Outlined.PhoneAndroid,
            if (recordings.isEmpty()) "No recordings stored" else if (recordings.size == 1) "1 recording stored" else "${recordings.size} recordings stored", listOf(
            Row.Choice(Icons.Outlined.CalendarMonth, "Keep recordings for", when (s.keepDays) { 0 -> "Forever"; 7 -> "7 days"; else -> "30 days" }, listOf("7 days", "30 days", "Forever")) { x, v ->
                x.copy(keepDays = when (v) { "7 days" -> 7; "Forever" -> 0; else -> 30 })
            },
            Row.Action(Icons.Outlined.FileUpload, "Back up clips and notes", "Save a file") {
                backupTo.launch("OBS Director clips " + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".zip")
            },
            Row.Action(Icons.Outlined.FileDownload, "Restore from a backup", "Choose a file") { restoreFrom.launch(arrayOf("application/zip", "application/octet-stream")) },
            Row.Action(Icons.Outlined.DeleteSweep, "Delete all recordings and clips",
                if (recordings.isEmpty()) "None stored" else "${recordings.size} stored") { if (recordings.isNotEmpty()) confirmClear = true },
            Row.Switch(Icons.Outlined.LightMode, "Keep the screen on", s.keepScreenOn) { x, v -> x.copy(keepScreenOn = v) },
            Row.Switch(Icons.Outlined.PictureInPictureAlt, "Floating bubble when you leave", s.bubble) { x, v -> x.copy(bubble = v) },
        ) + (if (s.bubble && !canBubble) listOf(
            Row.Action(Icons.Outlined.PictureInPictureAlt, "Allow the bubble over other apps", "Allow") {
                dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, ("package:" + context.packageName).toUri()))
            },
        ) else emptyList()) + listOf(
            Row.Choice(Icons.Outlined.Vibration, "Vibration", listOf("Off", "Light", "Medium", "Strong")[s.haptics.coerceIn(0, 3)], listOf("Off", "Light", "Medium", "Strong")) { x, v ->
                x.copy(haptics = listOf("Off", "Light", "Medium", "Strong").indexOf(v).coerceAtLeast(0))
            },
            Row.Choice(Icons.Outlined.TouchApp, "Touch sound", if (s.touchSound == 0) "Off" else "${s.touchSound}%", listOf("Off", "25%", "50%", "75%", "100%")) { x, v ->
                x.copy(touchSound = if (v == "Off") 0 else v.removeSuffix("%").toInt())
            },
            // Android limits apps' background use unless told not to; this is the usual reason an app stops by itself
            Row.Action(Icons.Outlined.BatteryAlert, "Battery use in the background",
                if (batteryOk) "Unrestricted" else "Optimised · tap to change") {
                dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
        )),
        Group("help", "Help and about", Icons.AutoMirrored.Outlined.HelpOutline, "Version ${Updates.CURRENT_VERSION}", listOf(
            Row.Action(Icons.AutoMirrored.Outlined.HelpOutline, "How OBS Director works", "Open") { help = true },
            // the tips that replaced the sentences on Monitor, back on Monitor until Got it
            Row.Action(Icons.Outlined.Lightbulb, "Show the tips again", if (s.backTipSeen) "Show" else "On Monitor") {
                Prefs.update { it.copy(backTipSeen = false) }; Director.toast("The tips are back on Monitor.")
            },
            // everything that went wrong, and why Android ended the app, as one file to send for diagnosis
            Row.Action(Icons.Outlined.IosShare, "Share the log", "${dev.sharptalons.obsdirector.core.AppLog.sizeKb()} KB") { dev.sharptalons.obsdirector.core.AppLog.share(context) },
            Row.Action(Icons.Outlined.DeleteSweep, "Clear the log", "Clear") {
                dev.sharptalons.obsdirector.core.AppLog.clear(); Director.toast("Log cleared.")
            },
        )),
    )

    // Back on a group returns to the list of groups, not to Monitor
    var group by settingsGroup
    androidx.activity.compose.BackHandler(enabled = group != null) { group = null }
    val g = groups.firstOrNull { it.id == group }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (g == null) {
            ScreenTitle("Settings")
            Section(padding = 0.dp, gap = 0.dp, divider = false) {
                groups.forEachIndexed { i, grp -> SettingItem(grp.icon, grp.title, i > 0, value = grp.summary, onClick = { group = grp.id }) }
            }
        } else {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to Settings", T.text) { group = null }
                Text(g.title, style = Type.title, modifier = Modifier.semantics { heading() })
            }
            // how full the phone is comes first on This phone: clips and saved sound live here
            if (g.id == "phone") PhoneSpaceRow()
            Section(padding = 0.dp, gap = 0.dp, divider = false) {
                g.rows.forEachIndexed { i, r ->
                    val divider = i > 0
                    when (r) {
                        is Row.Switch -> SettingItem(r.icon, r.label, divider, checked = r.on, onClick = { Prefs.update { x -> r.set(x, !r.on) } })
                        is Row.Choice -> SettingItem(r.icon, r.label, divider, value = r.value, onClick = { sheet = r.label })
                        is Row.Action -> SettingItem(r.icon, r.label, divider, value = r.value, onClick = r.onClick)
                        is Row.Info -> SettingItem(r.icon, r.label, divider, value = r.value)
                    }
                }
            }
            // the live picture moved here from Monitor: it's for checking framing, now and then
            if (g.id == "listening") LivePicture(link == LinkState.LOST)
            if (g.id == "help") AboutSection()
        }
    }

    val open = groups.flatMap { it.rows }.filterIsInstance<Row.Choice>().firstOrNull { it.label == sheet }
    if (open != null) {
        ChoiceSheet(open.label, open.options, open.value, onPick = { v ->
            Prefs.update { x -> open.pick(x, v) }
            // feel the new strength straight away
            if (open.label == "Vibration") Director.vibrate(FeedbackTokens.PREVIEW)
            if (open.label == "Touch sound") dev.sharptalons.obsdirector.core.Feedback.playTap(Prefs.settings.value.touchSound)
            sheet = null
        }, onDismiss = { sheet = null })
    }
    if (renaming) RenameDialog(s.deviceName) { renaming = false }
    if (choosingOutput) {
        // "Automatic" first, then every output connected now, by name.
        val labels = listOf("Automatic (what the phone uses)") + outputs.map { it.label }
        val current = if (chosen == null) labels[0] else chosen.label
        ChoiceSheet("Play through", labels, current, onPick = { v ->
            val key = outputs.firstOrNull { it.label == v }?.key ?: "auto"
            Prefs.update { it.copy(outputPref = key) }
            choosingOutput = false
        }, onDismiss = { choosingOutput = false })
    }
    if (help) HelpDialog { help = false }
    if (confirmClear) ConfirmDelete(
        title = "Delete all recordings and clips?",
        body = "Removes every recording, clip, note and saved audio from this phone. The recordings on the PC aren't touched. " +
            "A recording OBS is making now keeps going, without its clips.",
        onConfirm = { val n = dev.sharptalons.obsdirector.core.ClipStore.clearAll(); Director.toast(if (n == 1) "1 recording deleted" else "$n recordings deleted") },
        onDone = { confirmClear = false },
    )
}

@Composable
private fun RenameDialog(current: String, onDone: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = T.surface,
        title = { Text("This phone in OBS", style = Type.cardTitle) },
        text = {
            Column {
                Text("Volunteers see this name in the OBS dock. A new name shows from the next connection.", style = Type.small)
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true,
                    label = { Text("Name") }, colors = fieldColors(), textStyle = Type.body, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) Prefs.update { it.copy(deviceName = name.trim()) }; onDone() }) { Text("Save", color = T.accent) } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel", color = T.text2) } },
    )
}

/** Asks once before deleting something that can't come back. */
@Composable
fun ConfirmDelete(title: String, body: String, confirmLabel: String = "Delete", onConfirm: () -> Unit, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = T.surface,
        title = { Text(title, style = Type.cardTitle) },
        text = { Text(body, style = Type.body.copy(color = T.text2)) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDone() }) { Text(confirmLabel, color = T.negative) } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel", color = T.text2) } },
    )
}

/** A short guide to the whole app, from About in Settings. */
@Composable
private fun HelpDialog(onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = T.surface,
        title = { Text("How OBS Director works", style = Type.cardTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HowStep("1", "Connect", "Open OBS with the plugin on the PC, on the same Wi-Fi. Tap the connect icon at the top and choose the PC. The first time, click Allow on the PC.")
                HowStep("2", "Listen", "Turn on Listen on Monitor to hear the OBS mix. Choose where it plays in Settings, under Listening.")
                HowStep("3", "Mark clips", "Tap Clip when something good happens and End when it's over. The clip starts a little before your tap, so you won't miss the start.")
                HowStep("4", "Use the clips", "Recordings lists each recording with its clips. Play, adjust, add a note, share, or export the list for your editor.")
                HowStep("5", "Talk to the desk", "The Desk tab is a group chat with the OBS dock and other phones. Alerts, like a full disk, show up there too.")
                HowStep("6", "Stage mode", "The masks icon at the top shows a big, dim timer and Clip button for use beside a stage.")
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done", color = T.accent) } },
    )
}

/** Version, updates and what the app talks to: the end of Help and about. */
@Composable
private fun AboutSection() {
    Section {
        Column {
            Text("${Updates.NAME} ${Updates.CURRENT_VERSION}", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium))
            val plugin = Director.pluginVersion
            val app = Updates.CURRENT_VERSION.substringBefore('-')
            Text(
                when {
                    plugin.isBlank() -> "Released together with the OBS plugin, same version number"
                    plugin == app -> "Same version as the plugin"
                    else -> "The plugin on the PC is $plugin. Install both from the same release so they match."
                },
                style = Type.small.copy(fontSize = 14.sp, color = if (plugin.isNotBlank() && plugin != app) T.warning else T.muted),
            )
        }
        UpdateRow()
        Text("Settings, clips and saved audio stay on this phone. The app talks only to the OBS PC you connect to, and to GitHub to check for updates.", style = Type.small)
    }
}
