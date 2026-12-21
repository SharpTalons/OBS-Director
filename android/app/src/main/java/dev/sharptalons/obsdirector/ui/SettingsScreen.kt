package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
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
import androidx.compose.material.icons.outlined.SaveAlt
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
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Replay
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
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Movie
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

private class Group(val title: String, val rows: List<Row>)

private val formatLabels = mapOf("Resolve EDL" to "DaVinci Resolve", "CSV" to "Spreadsheet", "Text" to "Plain list")

private fun secs(v: String) = v.removeSuffix(" s").toFloat()

/**
 * Settings: one list in coloured groups. Switches flip in place; a choice opens a short sheet
 * from the bottom. Everything is saved on this phone as soon as it changes.
 */
@Composable
fun SettingsScreen(onConnect: () -> Unit) {
    val s by Prefs.settings.collectAsState()
    val link by Director.link.collectAsState()
    val canSendClipList by Director.canSendClipList.collectAsState()
    val videoApproval by dev.sharptalons.obsdirector.core.Booth.approval.collectAsState()
    val pc by Director.pc.collectAsState()
    val output by Director.router.outputName.collectAsState()
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var choosingOutput by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var showFiles by rememberSaveable { mutableStateOf(false) }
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
    val busy by dev.sharptalons.obsdirector.core.Busy.now.collectAsState()
    // one file with every clip, its note and its sound, to keep somewhere safe or move to another phone
    // Files: the folder the person picks once; saved videos, clips and lists go in OBS Director there
    val pickFolder = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { dev.sharptalons.obsdirector.core.SavedFiles.choose(context, uri); dev.sharptalons.obsdirector.core.Director.toast("Saved files now go to " + dev.sharptalons.obsdirector.core.SavedFiles.chosenFolder(context)) }
    }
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

    // In the order you meet them: connect and listen, make clips, the booth and the PC, run the show,
    // be told, keep files, the phone itself, then help when something goes wrong.
    val groups = listOf(
        // the OBS PC itself is the card at the top
        Group("Connection", listOf(
            Row.Action(Icons.Outlined.PhoneAndroid, "This phone in OBS", s.deviceName) { renaming = true },
        )),
        Group("Listening", listOf(
            Row.Action(Icons.Outlined.Headphones, "Play through", playThrough) { choosingOutput = true },
            Row.Switch(Icons.Outlined.PlayArrow, "Start listening when connected", s.autoListen) { x, v -> x.copy(autoListen = v) },
            Row.Action(Icons.AutoMirrored.Outlined.VolumeUp, "Play a test sound", "Play") { dev.sharptalons.obsdirector.audio.TestSound.play(Director.router) },
            // turns the live mix down while a clip or an OBS recording's AAC plays, so it can be heard over it
            // three clear steps, not a slider whose 80% looks empty
            Row.Choice(Icons.Outlined.VolumeDown, "When you play a clip, lower the mix", duckLabel(s.duckPct), listOf("By 80%", "By 90%", "All the way")) { x, v ->
                x.copy(duckPct = when (v) { "All the way" -> 100; "By 90%" -> 90; else -> 80 })
            },
        )),
        Group("Clips", listOf(
            // "Clip that": how far back the one-tap clip reaches
            Row.Choice(Icons.Outlined.Replay, "Clip that saves the last", if (s.clipLastSec >= 60) "1 min" else "${s.clipLastSec} s", listOf("15 s", "30 s", "1 min")) { x, v ->
                x.copy(clipLastSec = when (v) { "15 s" -> 15; "1 min" -> 60; else -> 30 })
            },
            // a clip left running by mistake asks after this long, and again each time after
            Row.Choice(Icons.Outlined.Timer, "Ask \"Still clipping?\" after", if (s.remindMin == 0) "Never" else "${s.remindMin} min", listOf("Never", "5 min", "10 min", "20 min")) { x, v ->
                x.copy(remindMin = if (v == "Never") 0 else v.removeSuffix(" min").toInt())
            },
            // "Clip 2" where it starts, "Clip 2 – Choir intro" where it ends (once the note is in)
            Row.Switch(Icons.Outlined.Bookmark, "Chapter markers in the OBS recording", s.chapters) { x, v -> x.copy(chapters = v) },
            Row.Choice(Icons.Outlined.IosShare, "Export as", formatLabels[s.exportFormat] ?: s.exportFormat, formatLabels.values.toList()) { x, v ->
                x.copy(exportFormat = formatLabels.entries.first { it.value == v }.key)
            },
        )),
        Group("Booth and PC", listOf(
            // the .edl and .csv beside the recording on the PC: only the controller's list is saved there
            if (canSendClipList) Row.Choice(Icons.AutoMirrored.Outlined.List, "Clip list on the PC", if (s.sidecar) "Automatically" else "Only when I send it",
                listOf("Automatically", "Only when I send it")) { x, v -> x.copy(sidecar = v == "Automatically") }
            else Row.Info(Icons.AutoMirrored.Outlined.List, "Clip list on the PC", "Controller only"),
            // the booth list on the PC (0.18 on): others suggest, the controller decides
            if (canSendClipList) Row.Info(Icons.Outlined.Groups, "Booth list", "Your clips go straight on it")
            else Row.Choice(Icons.Outlined.Groups, "Suggest my clips to the booth", if (s.suggestAuto) "Automatically" else "Only when I tap",
                listOf("Only when I tap", "Automatically")) { x, v -> x.copy(suggestAuto = v == "Automatically") },
            // the real videos Clip Cutter makes on the PC
            if (canSendClipList) Row.Action(Icons.Outlined.Movie, "Videos others ask for", if (videoApproval) "Wait for my approval" else "Made straight away") {
                dev.sharptalons.obsdirector.core.Booth.setApproval(!videoApproval)
            } else Row.Info(Icons.Outlined.Movie, "Videos you ask for", if (videoApproval) "The controller approves" else "Made straight away"),
            // once a recording is synced, which clips take its clean sound (D3)
            Row.Choice(Icons.Outlined.Sync, "Use the OBS copy for", if (s.repairEveryClip) "Every clip in a synced recording" else "Only choppy clips",
                listOf("Only choppy clips", "Every clip in a synced recording")) { x, v -> x.copy(repairEveryClip = v.startsWith("Every")) },
        )),
        Group("Recording and stream", listOf(
            // stopping the service recording can't be undone: never shorter than a second
            Row.Choice(Icons.Outlined.Timer, "Hold to stop recording", "${s.holdMs.coerceAtLeast(1000) / 1000} s", listOf("1 s", "2 s")) { x, v ->
                x.copy(holdMs = (secs(v) * 1000).toInt())
            },
            // each recording's AAC copy comes to this phone when it stops; the switch on Monitor changes it for one
            Row.Switch(Icons.Outlined.Sync, "Save sound to this phone", s.syncDefault) { x, v -> x.copy(syncDefault = v) },
        )),
        Group("Alerts", listOf(
            Row.Choice(Icons.Outlined.VolumeOff, "Warn if the mix is silent for", if (s.silenceSeconds == 0) "Off" else "${s.silenceSeconds} s", listOf("Off", "10 s", "20 s", "30 s")) { x, v ->
                x.copy(silenceSeconds = if (v == "Off") 0 else secs(v).toInt())
            },
            Row.Switch(Icons.Outlined.Stop, "Warn if someone else stops the recording", s.alertRecStop) { x, v -> x.copy(alertRecStop = v) },
            Row.Choice(Icons.Outlined.Storage, "Warn if disk space drops below", "${s.diskHours} h", listOf("1 h", "2 h", "4 h")) { x, v -> x.copy(diskHours = v.removeSuffix(" h").toInt()) },
            Row.Choice(Icons.Outlined.ShowChart, "Warn if dropped frames pass", "${s.dropsPerMinute} a minute", listOf("50 a minute", "100 a minute", "500 a minute")) { x, v ->
                x.copy(dropsPerMinute = v.substringBefore(' ').toInt())
            },
            Row.Choice(Icons.Outlined.BatteryAlert, "Warn if the battery drops below", if (s.batteryWarn == 0) "Off" else "${s.batteryWarn}%", listOf("Off", "20%", "15%", "10%")) { x, v ->
                x.copy(batteryWarn = if (v == "Off") 0 else v.removeSuffix("%").toInt())
            },
        )),
        Group("Files and storage", listOf(
            // everything saved goes in one OBS Director folder; its page (F1) says what's inside and lets you change it
            Row.Action(Icons.Outlined.Folder, "Files", dev.sharptalons.obsdirector.core.SavedFiles.chosenFolder(context) + " › OBS Director") { showFiles = true },
            Row.Choice(Icons.Outlined.CalendarMonth, "Keep sessions without clips for", when (s.keepDays) { 0 -> "Forever"; 7 -> "7 days"; else -> "30 days" }, listOf("7 days", "30 days", "Forever")) { x, v ->
                x.copy(keepDays = when (v) { "7 days" -> 7; "Forever" -> 0; else -> 30 })
            },
            Row.Action(Icons.Outlined.FileUpload, "Back up clips and notes", "Save a file") {
                backupTo.launch("OBS Director clips " + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".zip")
            },
            Row.Action(Icons.Outlined.FileDownload, "Restore from a backup", "Choose a file") { restoreFrom.launch(arrayOf("application/zip", "application/octet-stream")) },
            Row.Action(Icons.Outlined.DeleteSweep, "Delete all recordings and clips",
                if (recordings.isEmpty()) "None stored" else "${recordings.size} stored") { if (recordings.isNotEmpty()) confirmClear = true },
        )),
        Group("This phone", listOf(
            Row.Switch(Icons.Outlined.LightMode, "Keep the screen on", s.keepScreenOn) { x, v -> x.copy(keepScreenOn = v) },
            Row.Switch(Icons.Outlined.PictureInPictureAlt, "Floating bubble when you leave", s.bubble) { x, v -> x.copy(bubble = v) },
        ) + (if (s.bubble && !canBubble) listOf(
            Row.Action(Icons.Outlined.PictureInPictureAlt, "Allow the bubble over other apps", "Allow") {
                dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + context.packageName)))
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
                if (batteryOk) "Unrestricted" else "Optimised by Android · tap to change") {
                dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
        )),
        Group("Help and troubleshooting", listOf(
            Row.Action(Icons.Outlined.Info, "The three steps: connect, listen, clip", "Show") { Prefs.update { it.copy(walkthroughSeen = false) } },
            // everything that went wrong, and why Android ended the app, as one file to send for diagnosis
            // saved straight to its own Logs folder, or sent with the share sheet; writing the file takes a moment
            Row.Action(Icons.Outlined.SaveAlt, "Save the log",
                if ("logsave" in busy) "Saving…" else "OBS Director › Logs") {
                dev.sharptalons.obsdirector.core.Busy.launch(scope, "logsave") { dev.sharptalons.obsdirector.core.AppLog.saveToPhone(context) }
            },
            Row.Action(Icons.Outlined.IosShare, "Share the log",
                if ("log" in busy) "Preparing…" else "${dev.sharptalons.obsdirector.core.AppLog.sizeKb()} KB") {
                dev.sharptalons.obsdirector.core.Busy.launch(scope, "log") { dev.sharptalons.obsdirector.core.AppLog.share(context) }
            },
            Row.Action(Icons.Outlined.DeleteSweep, "Clear the log", "Clear") {
                dev.sharptalons.obsdirector.core.AppLog.clear(); Director.toast("Log cleared.")
            },
        )),
    )

    var query by rememberSaveable { mutableStateOf("") }
    var searchSays by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    // search: a setting shows if its name, its value or its group's name has what was typed
    val shownGroups = if (q.isEmpty()) groups else groups.mapNotNull { g ->
        val rows = if (g.title.lowercase().contains(q)) g.rows else g.rows.filter { r ->
            r.label.lowercase().contains(q) || when (r) { is Row.Choice -> r.value.lowercase().contains(q); is Row.Action -> r.value.lowercase().contains(q); else -> false }
        }
        if (rows.isEmpty()) null else Group(g.title, rows)
    }
    val aboutMatches = q.isEmpty() || listOf("about", "version", "update", "help", "how", "back", "privacy", Updates.CURRENT_VERSION).any { it.contains(q) || q.contains(it) }

    Column(Modifier.semantics { paneTitle = "Settings" }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // the OBS PC: who this phone is connected to, and the plugin's version there
        if (q.isEmpty()) ConnectionCard(link, pc, onConnect)
        // the browser version's link on that PC, with its QR code, while connected
        val webIp = pc?.ip
        if (q.isEmpty() && link == LinkState.CONNECTED && !webIp.isNullOrBlank()) BrowserLinkCard(webIp)
        SearchPill(query, { query = it.take(40) }, "Search settings", Modifier.padding(top = 4.dp), onStatus = { searchSays = it })
        if (searchSays.isNotEmpty()) Text(searchSays, style = Type.small, modifier = Modifier.padding(start = 16.dp))
        if (shownGroups.isEmpty() && !aboutMatches) Text("No setting matches \"${query.trim()}\". Try another word, such as sound, clips or battery.",
            style = Type.body.copy(color = T.text2), modifier = Modifier.padding(16.dp))
        shownGroups.forEach { g ->
            GroupLabel(g.title, Modifier.padding(top = 8.dp))
            Section(padding = 0.dp, gap = 0.dp) {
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
        }
        if (aboutMatches) GroupLabel("About", Modifier.padding(top = 8.dp))
        if (aboutMatches) Section {
            Column {
                Text("${Updates.NAME} ${Updates.CURRENT_VERSION}", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                val plugin = Director.pluginVersion
                val app = Updates.CURRENT_VERSION.substringBefore('-')
                Text(
                    when {
                        plugin.isBlank() -> "Released together with the OBS plugin, same version number"
                        plugin == app -> "Same version as the plugin"
                        else -> "The plugin on the PC is $plugin. Install both from the same release so they match."
                    },
                    style = Type.support.copy(color = if (plugin.isNotBlank() && plugin != app) T.warning else T.muted),
                )
            }
            UpdateRow()
            Column {
                Text("Back on Monitor", style = Type.body)
                Text("While monitoring, Back twice stops it. Otherwise Back leaves the app, as it does anywhere on Android. To disconnect or close the app, hold the mark at the top left.",
                    style = Type.support)
            }
            OutlineButton("How OBS Director works", Icons.AutoMirrored.Outlined.HelpOutline, Modifier.fillMaxWidth()) { help = true }
            Text("Settings, clips and saved audio stay on this phone. The app talks only to the OBS PC you connect to, and to GitHub to check for updates.", style = Type.small)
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
    if (showFiles) FilesPage(onChange = { pickFolder.launch(null) },
        onStandard = if (s.filesTree.isNotEmpty()) ({ dev.sharptalons.obsdirector.core.SavedFiles.forget() }) else null,
        onClose = { showFiles = false })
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

/** A setting with a 50–100% slider under its name: the value shows as you drag, and saves on release. */
/** The dip while a clip plays, as Settings names it: 80%, 90% or silent (a value saved between them goes to the nearest). */
private fun duckLabel(pct: Int): String = when {
    pct >= 95 -> "All the way"
    pct >= 85 -> "By 90%"
    else -> "By 80%"
}

/**
 * The OBS PC as a card at the top of Settings (Material You): a "cookie" badge, the PC's name, and
 * whether it's connected with the plugin's version there. Tap it to connect, change or disconnect.
 */
@Composable
internal fun ConnectionCard(link: LinkState, pc: dev.sharptalons.obsdirector.core.FoundPc?, onConnect: () -> Unit) {
    val connected = link == LinkState.CONNECTED
    val plugin = Director.pluginVersion.ifBlank { pc?.plugin ?: "" }
    val settings by Prefs.settings.collectAsState()
    val name = when { pc != null -> pc.name.ifBlank { pc.ip }; else -> settings.lastPcName.ifBlank { "No PC yet" } }
    val line = when (link) {
        LinkState.CONNECTED -> "Connected" + if (plugin.isNotBlank()) " · plugin $plugin" else ""
        LinkState.CONNECTING -> "Connecting…"
        LinkState.LOST -> "Connection lost · reconnecting"
        LinkState.DISCONNECTED -> "Not connected · tap to connect"
    }
    val bg = if (connected) T.primaryContainer else T.surface
    val ink = if (connected) T.onPrimaryContainer else T.text
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(bg).clickable(role = Role.Button, onClickLabel = if (connected) "Change or disconnect" else "Connect", onClick = onConnect)
            .semantics(mergeDescendants = true) { contentDescription = "OBS PC: $name. $line" }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(56.dp).clip(CookieShape(8, 0.07f)).background(if (connected) T.primary else T.raised), contentAlignment = Alignment.Center) {
            Icon(if (connected) Icons.Outlined.Wifi else Icons.Outlined.WifiOff, null, tint = if (connected) T.onPrimary else T.text2, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.body.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = ink), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(line, style = Type.meta.copy(color = if (connected) ink else if (link == LinkState.LOST || link == LinkState.CONNECTING) T.warning else T.text2))
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = ink)
    }
}
