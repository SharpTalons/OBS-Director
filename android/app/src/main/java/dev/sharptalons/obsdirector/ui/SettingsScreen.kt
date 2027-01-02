package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.TextSize
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.audio.SpectrumAverage
import dev.sharptalons.obsdirector.audio.SpectrumSpeed
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Need
import dev.sharptalons.obsdirector.core.allowedLine
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.SettingWords
import dev.sharptalons.obsdirector.core.searchSettings
import dev.sharptalons.obsdirector.update.UpdateController
import dev.sharptalons.obsdirector.update.Updates
import kotlinx.coroutines.launch

/** One setting, as its page and the search both show it. */
private sealed class Item(val id: String, val label: String, val value: String, val words: String) {
    /** a switch that flips in place */
    class Toggle(id: String, label: String, val sub: String?, val on: Boolean, val set: (Boolean) -> Unit, words: String = "") : Item(id, label, sub ?: "", words)
    /** 2 to 4 short options, chosen right there as a connected button group */
    class Choice(id: String, label: String, val sub: String?, val options: List<String>, val current: String, val pick: (String) -> Unit, words: String = "") : Item(id, label, current, words)
    /** a longer list: today's sheet */
    class Sheet(id: String, label: String, value: String, val options: List<String>, val pick: (String) -> Unit, words: String = "") : Item(id, label, value, words)
    /** opens something, or does it */
    class Action(id: String, label: String, value: String, val red: Boolean = false, val chevron: Boolean = true, val run: () -> Unit, words: String = "") : Item(id, label, value, words)
    class Info(id: String, label: String, value: String, words: String = "") : Item(id, label, value, words)
    /** an amount on a scale: [steps] left to right, [at] the stored one (kept as it is until the person slides) */
    class Slider(id: String, label: String, val sub: String?, val steps: List<Int>, val at: Int, val say: (Int) -> String, val pick: (Int) -> Unit,
                 val ends: Pair<String, String>? = null, words: String = "", val onStep: ((Int) -> Unit)? = null,
                 val below: @Composable (Int) -> Unit = {}) : Item(id, label, say(steps[nearestStep(steps, at)]), words)
    /** a small heading inside a page; search passes it by */
    class Head(id: String, label: String) : Item(id, label, "", "")
    /** a picture of what the page's settings do; search passes it by */
    class Preview(id: String, val draw: @Composable () -> Unit) : Item(id, "", "", "")
    /** a piece of its own (the update row, a warning with its fix) */
    class Custom(id: String, label: String, words: String = "", val draw: @Composable () -> Unit) : Item(id, label, "", words)
}

private class Page(val id: String, val title: String, val icon: ImageVector, val summary: String, val warn: Boolean, val items: List<Item>, val group: String = "")

/** The page each page's Back goes to ("" is the first page). */
private fun parentOf(page: String) = if (page == "storage") "files" else ""

/**
 * Settings: the PC, the browser link, search, then ten rows under four headings that each open their own page (back,
 * title, its settings). A value stands under its name, never cut. An amount on a scale is a slider; two to four words
 * to choose between are a connected button group; longer lists open today's sheet; switches flip in place. Search lists matching settings from every page and
 * changes them there. Everything is saved on this phone as soon as it changes, under today's keys.
 */
@Composable
fun SettingsScreen(modifier: Modifier, onConnect: () -> Unit, onGo: (String) -> Unit) {
    var page by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    // each page keeps its own scroll place, so Back comes to the same spot
    val firstScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    val pageScroll = rememberSaveable(page, saver = ScrollState.Saver) { ScrollState(0) }
    androidx.activity.compose.BackHandler(enabled = page.isNotEmpty()) { page = parentOf(page) }
    val pages = settingsPages(onConnect) { page = it }
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 720.dp
        if (wide) Row(Modifier.fillMaxSize()) {
            // list left, the page right
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(firstScroll).padding(16.dp)) { FirstPage(pages, query, { query = it }, onConnect, chosen = page.ifEmpty { "listening" }) { page = it } }
            Column(Modifier.weight(1.3f).fillMaxHeight().verticalScroll(pageScroll).padding(16.dp)) {
                PageBody(pages, page.ifEmpty { "listening" }, onGo, back = if (page == "storage") ({ page = "files" }) else null)
            }
        } else if (page.isEmpty()) Column(Modifier.fillMaxSize().verticalScroll(firstScroll).padding(16.dp)) { FirstPage(pages, query, { query = it }, onConnect, null) { page = it } }
        else Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(16.dp)) { PageBody(pages, page, onGo, back = { page = parentOf(page) }) }
    }
}

/** Every page and its settings, built from what is stored now. */
@Composable
private fun settingsPages(onConnect: () -> Unit, open: (String) -> Unit): List<Page> {
    val s by Prefs.settings.collectAsState()
    val canSendClipList by Director.canSendClipList.collectAsState()
    val videoApproval by dev.sharptalons.obsdirector.core.Booth.approval.collectAsState()
    val output by Director.router.outputName.collectAsState()
    val outputs by Director.router.available.collectAsState()
    val recordings by dev.sharptalons.obsdirector.core.ClipStore.recordings.collectAsState()
    val busy by dev.sharptalons.obsdirector.core.Busy.now.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    var restore by rememberSaveable { mutableStateOf(false) }
    var captions by rememberSaveable { mutableStateOf(false) }
    val captionsOn by dev.sharptalons.obsdirector.core.CaptionSettings.on.collectAsState()
    val captionsLanguage by dev.sharptalons.obsdirector.core.CaptionSettings.language.collectAsState()
    val captionsCantRun by dev.sharptalons.obsdirector.core.CaptionNative.cantRun.collectAsState()
    val slowForCaptions = remember {
        val info = android.app.ActivityManager.MemoryInfo()
        context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(info)
        dev.sharptalons.obsdirector.core.CaptionModel.slow(info.totalMem)
    }
    val restoreFile by dev.sharptalons.obsdirector.core.RestoreFile.status.collectAsState()
    val chosen = outputs.firstOrNull { it.key == s.outputPref }
    val playThrough = when {
        s.outputPref == "auto" -> "Automatic · $output"
        chosen != null -> chosen.label
        else -> "Not connected · $output for now"
    }
    // one file with every clip, its note and its sound, to keep somewhere safe or move to another phone
    val backupTo = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val n = dev.sharptalons.obsdirector.core.Backup.write(context, uri)
            Director.toast(if (n < 0) "Couldn't save the backup." else if (n == 1) "Backed up 1 clip." else "Backed up $n clips.")
        }
    }
    // the permissions, read again each time Settings comes back to the front, so every row says the new state
    val permissions = rememberPermissionAsk()
    val canBubble = Need.OVERLAY in permissions.allowed
    val batteryOk = Need.BACKGROUND in permissions.allowed
    fun set(change: (dev.sharptalons.obsdirector.core.Settings) -> dev.sharptalons.obsdirector.core.Settings) = Prefs.update(change)
    fun openBattery() = permissions.ask(Need.BACKGROUND)
    fun openOverlay() = permissions.ask(Need.OVERLAY)
    val folder = dev.sharptalons.obsdirector.core.SavedFiles.chosenFolder(context)
    val plugin = Director.pluginVersion
    val app = Updates.CURRENT_VERSION.substringBefore('-')
    val update = UpdateController.update
    fun size(i: Int) = TextSize.FACTORS[i] / TextSize.FACTORS[s.textSize]
    val vibration = listOf("Off", "Light", "Medium", "Strong")
    val hold = holdWords(s.holdMs.coerceAtLeast(1000))
    val speed = SpectrumSpeed.of(s.spectrumSpeed)
    val average = SpectrumAverage.of(s.spectrumAverage)
    val allowedAll = permissions.allowed.containsAll(permissions.needs)
    val bubbleBlocked = s.bubble && !canBubble
    fun minutes(m: Int) = if (m == 0) "Never" else "$m min"
    fun secondsOrOff(v: Int) = if (v == 0) "Off" else "$v s"
    fun percentOrOff(v: Int) = if (v == 0) "Off" else "$v%"
    fun perMinute(v: Int) = "$v a minute"

    val pages = listOf(
        Page("listening", "Listening", Icons.Outlined.Headphones, if (s.autoListen) playThrough else "$playThrough · starts when you switch it on", false, listOf(
            Item.Sheet("output", "Play through", playThrough, listOf("Automatic (what the phone uses)") + outputs.map { it.label }, { v ->
                set { it.copy(outputPref = outputs.firstOrNull { o -> o.label == v }?.key ?: "auto") }
            }, words = "output speaker headphones bluetooth sound"),
            Item.Toggle("connectOnOpen", "Connect by itself when the app opens", "To the PC used last, unless you disconnected", s.connectOnOpen,
                { v -> set { it.copy(connectOnOpen = v) } }, "automatic reconnect pc"),
            Item.Toggle("autoListen", "Start listening when connected", null, s.autoListen, { v -> set { it.copy(autoListen = v) } }, "sound mix"),
            Item.Action("test", "Play a test sound", "Play", run = { dev.sharptalons.obsdirector.audio.TestSound.play(Director.router) }, words = "sound speaker"),
            // turns the live mix down while a clip or an OBS recording's AAC plays, so it can be heard over it
            Item.Slider("duck", "When you play a clip, lower the mix", null, Amounts.DUCK, s.duckPct, { if (it >= 100) "Silent" else "$it%" },
                { v -> set { it.copy(duckPct = v) } }, ends = "80%" to "Silent", words = "sound duck volume"),
        ), "Sound"),
        // both are read every frame, so they work at once on what is playing
        Page("spectrum", "Spectrum", Icons.Outlined.GraphicEq, "Averaging ${average.label.replaceFirstChar { it.lowercase() }} · speed ${speed.label.lowercase()}", false, listOf(
            Item.Preview("preview") { SpectrumPreview() },
            Item.Slider("average", "Averaging", "How wide a band each point of the line covers. A clear note shows its true level at every step. A full-level tone reads 0 dB.", SpectrumAverage.entries.map { it.ordinal }, average.ordinal,
                { SpectrumAverage.of(it).label }, { v -> set { it.copy(spectrumAverage = v) }; SpectrumLive.average = null },
                ends = "Smoother" to "More detail", words = "spectrum smoothing octave analyser analyzer RTA", onStep = { SpectrumLive.average = it; Feedback.mark() }),
            Item.Slider("speed", "Speed", "How fast the line falls back", SpectrumSpeed.entries.map { it.ordinal }, speed.ordinal,
                { SpectrumSpeed.of(it).label }, { v -> set { it.copy(spectrumSpeed = v) }; SpectrumLive.speed = null },
                ends = "Very slow" to "Very fast", words = "spectrum smoothing fall analyser analyzer RTA", onStep = { SpectrumLive.speed = it; Feedback.mark() }),
        ), "Sound"),
        Page("clips", "Clips", Icons.Outlined.ContentCut, "Clip that saves ${lastWords(s.clipLastSec)} · " + (if (s.remindMin == 0) "never asks" else "asks after ${s.remindMin} min"), false, listOf(
            Item.Slider("clipLast", "Clip that saves the last", "Hold Start clip for 1 second", Amounts.CLIP_LAST, s.clipLastSec, ::lastWords,
                { v -> set { it.copy(clipLastSec = v) } }, ends = "10 s" to "2 min", words = "clip that last seconds"),
            // a clip left running by mistake asks after this long, and again each time after
            Item.Slider("remind", "Ask \"Still clipping?\" after", null, Amounts.REMIND, s.remindMin, ::minutes,
                { v -> set { it.copy(remindMin = v) } }, ends = "Never" to "60 min", words = "reminder running"),
            Item.Toggle("showTags", "Show tags", "On each clip in Recordings", s.showTags, { v -> set { it.copy(showTags = v) } }, "tag"),
            Item.Toggle("askNote", "Ask for a note after each clip", null, s.askNote, { v -> set { it.copy(askNote = v) } }, "note tags"),
            Item.Action("captions", "Automatic captions", captionsValue(dev.sharptalons.obsdirector.core.CaptionNative.supported, captionsOn, captionsLanguage, slowForCaptions, captionsCantRun),
                run = { captions = true }, words = "subtitles words speech language transcribe"),
        ), "Clips and recording"),
        Page("rec", "OBS recordings", Icons.Outlined.FiberManualRecord, "Hold Stop for $hold" + if (s.syncDefault) " · each recording syncs by itself" else "", false, listOf(
            // each recording's AAC copy comes to this phone when it stops; the switch on Monitor changes it for one
            Item.Toggle("syncDefault", "Sync each recording by itself", "OBS's clean sound goes into your session when OBS stops", s.syncDefault,
                { v -> set { it.copy(syncDefault = v) } }, "aac sync save sound to this phone"),
            // stopping the service recording can't be undone: never shorter than a second
            Item.Slider("hold", "Hold to stop recording", null, Amounts.HOLD, s.holdMs, { "${if (it % 1000 == 0) "${it / 1000}" else "${it / 1000f}"} s" },
                { v -> set { it.copy(holdMs = v) } }, ends = "1 s" to "3 s", words = "stop"),
        ), "Clips and recording"),
        Page("booth", "Booth", Icons.Outlined.DesktopWindows,
            if (canSendClipList) (if (s.sidecar) "Clip list sent automatically" else "Clip list only when you send it") else (if (s.suggestAuto) "Clips suggested to the booth automatically" else "Clips suggested when you send the list"), false, listOf(
            // the .edl and .csv beside the recording on the PC: only the controller's list is saved there
            if (canSendClipList) Item.Choice("sidecar", "Clip list on the PC", null, listOf("Automatically", "Only when I send it"), if (s.sidecar) "Automatically" else "Only when I send it", { v ->
                set { it.copy(sidecar = v == "Automatically") }
            }, "edl csv") else Item.Info("sidecar", "Clip list on the PC", "Controller only"),
            // the booth list on the PC: others suggest, the controller decides
            if (canSendClipList) Item.Info("boothList", "Booth list", "Your clips go straight on it")
            else Item.Choice("suggest", "My clips to the booth", null, listOf("Only when I send the list", "Automatically"), if (s.suggestAuto) "Automatically" else "Only when I send the list", { v ->
                set { it.copy(suggestAuto = v == "Automatically") }
            }),
            // the real videos Clip Cutter makes on the PC
            if (canSendClipList) Item.Choice("approval", "Videos others ask for", null, listOf("Wait for my approval", "Made straight away"),
                if (videoApproval) "Wait for my approval" else "Made straight away", { v -> dev.sharptalons.obsdirector.core.Booth.setApproval(v.startsWith("Wait")) }, "video extract")
            else Item.Info("approval", "Videos you ask for", if (videoApproval) "The controller approves" else "Made straight away", "video extract"),
        ), "Clips and recording"),
        Page("alerts", "Warnings", Icons.Outlined.NotificationsNone,
            listOf(if (s.silenceSeconds == 0) "Silence off" else "Silence ${s.silenceSeconds} s", "disk ${s.diskHours} h", "${s.dropsPerMinute} frames a minute",
                if (s.batteryWarn == 0) "battery off" else "battery ${s.batteryWarn}%").joinToString(" · "), false, listOf(
            Item.Slider("silence", "Warn if the mix is silent for", null, Amounts.SILENCE, s.silenceSeconds, ::secondsOrOff,
                { v -> set { it.copy(silenceSeconds = v) } }, ends = "Off" to "60 s", words = "alert sound quiet mic"),
            Item.Toggle("recStop", "Warn if someone else stops the recording", null, s.alertRecStop, { v -> set { it.copy(alertRecStop = v) } }, "alert"),
            Item.Slider("disk", "Warn if disk space drops below", null, Amounts.DISK, s.diskHours, { "$it h" },
                { v -> set { it.copy(diskHours = v) } }, ends = "1 h" to "12 h", words = "alert pc"),
            Item.Slider("drops", "Warn if dropped frames pass", null, Amounts.DROPS, s.dropsPerMinute, ::perMinute,
                { v -> set { it.copy(dropsPerMinute = v) } }, ends = "25" to "500", words = "alert stream"),
            Item.Slider("battery", "Warn if the battery drops below", null, Amounts.BATTERY, s.batteryWarn, ::percentOrOff,
                { v -> set { it.copy(batteryWarn = v) } }, ends = "Off" to "50%", words = "alert phone"),
        ), "This phone"),
        Page("look", "Look and feel", Icons.Outlined.Palette,
            if (bubbleBlocked) "The bubble isn't allowed over other apps" else "Text ${TextSize.NAMES[s.textSize].lowercase()} · vibration ${vibration[s.haptics.coerceIn(0, 3)].lowercase()}",
            bubbleBlocked, listOfNotNull(
            // saved on letting go, so the page doesn't jump under the finger; the line below shows the size meanwhile
            Item.Slider("textSize", "Text size", "On top of the phone's own text size", TextSize.FACTORS.indices.toList(), s.textSize, { TextSize.NAMES[it] },
                { v -> set { it.copy(textSize = v) } }, ends = "Smaller" to "Larger", words = "font larger smaller bigger largest smallest display",
                below = { i -> Text("10:00 · Sunday, 3 clips", modifier = Modifier.padding(top = 8.dp), style = Type.bodyLarge.copy(fontSize = Type.bodyLarge.fontSize * size(i), lineHeight = Type.bodyLarge.lineHeight * size(i))) }),
            Item.Toggle("keepScreenOn", "Keep the screen on", null, s.keepScreenOn, { v -> set { it.copy(keepScreenOn = v) } }, "display"),
            if (bubbleBlocked) Item.Custom("bubbleWarn", "Allow the bubble over other apps", "bubble") {
                FixCard("The bubble isn't allowed", "Android has to let OBS Director show over other apps.", "Allow") { openOverlay() }
            } else null,
            Item.Toggle("bubble", "Floating bubble when you leave", "Shows over other apps while you listen", s.bubble, { v -> set { it.copy(bubble = v) } }),
            Item.Slider("haptics", "Vibration", null, vibration.indices.toList(), s.haptics.coerceIn(0, 3), { vibration[it] },
                { v ->
                    set { it.copy(haptics = v) }
                    // feel the new strength straight away
                    Director.vibrate(FeedbackTokens.PREVIEW)
                }, ends = "Off" to "Strong", words = "haptic buzz", onStep = { Feedback.tick(it) }),
            // heard on letting go
            Item.Slider("touchSound", "Touch sound", null, Amounts.TOUCH, s.touchSound, ::percentOrOff,
                { v -> set { it.copy(touchSound = v) }; Feedback.playTap(v) }, ends = "Off" to "100%", words = "tap click volume"),
        ), "This phone"),
        Page("phone", "Phone and permissions", Icons.Outlined.PhoneAndroid,
            when { !batteryOk -> "Android may close the app in the background"; !allowedAll -> allowedLine(permissions.needs, permissions.allowed); else -> "${s.deviceName} · ${allowedLine(permissions.needs, permissions.allowed)}" },
            !batteryOk || !allowedAll, listOfNotNull(
            Item.Action("name", "This phone in OBS", s.deviceName, run = { renaming = true }, words = "name device"),
            // Android limits apps' background use unless told not to; this is the usual reason an app stops by itself
            if (!batteryOk) Item.Custom("batteryWarn", "Android may close the app", "battery") {
                FixCard("Android may close the app", "Battery use is optimised, so listening can stop while the screen is off.", "Let it run") { openBattery() }
            } else null,
            Item.Action("batteryUse", "Battery use in the background", if (batteryOk) "Unrestricted" else "Optimised by Android · tap to change", run = { openBattery() }),
        ) + permissions.needs.map { need ->
            Item.Custom(need.name, need.title, "permission permissions allow access " + need.why) {
                // the rows line up with the other pages', with the same hairlines
                Box(Modifier.fillMaxWidth().height(1.dp).background(T.rule))
                PermissionRow(need, permissions, edge = 0.dp)
                if (need == permissions.needs.last()) SaidOnReturn(permissions)
            }
        }, "This phone"),
        Page("files", "Storage and backup", Icons.Outlined.Storage, folder, false, listOf(
            // everything saved goes in one OBS Director folder; its page says what's inside and lets you change it
            Item.Action("files", "Files", "$folder · what is kept and how much room it takes", run = { open("storage") }, words = "folder storage space gallery"),
            // buttons, not a slider: a slip of the finger here would delete sound
            Item.Choice("keepDays", "Keep sessions without clips for", null, listOf("7 days", "30 days", "Forever"), when (s.keepDays) { 0 -> "Forever"; 7 -> "7 days"; else -> "30 days" }, { v ->
                set { it.copy(keepDays = when (v) { "7 days" -> 7; "Forever" -> 0; else -> 30 }) }
            }, "delete sound"),
            Item.Action("backup", "Back up clips and notes", "Save a file", run = {
                backupTo.launch("OBS Director clips " + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".zip")
            }),
            Item.Action("restore", "Restore my clips", "From the restore file or a backup", run = { restore = true }, words = "restore from a backup file choose"),
            // written by the app itself after changes: nothing to press
            Item.Info("restoreFile", "Restore file · " + if (restoreFile.savedAt == 0L) "not saved yet" else "saved " + dev.sharptalons.obsdirector.core.RestoreFile.timeWords(restoreFile.savedAt),
                restoreFile.problem ?: dev.sharptalons.obsdirector.core.SavedFiles.where(context, dev.sharptalons.obsdirector.core.SavedFiles.BACKUP), "backup automatic"),
            Item.Action("clearAll", "Delete all recordings and clips", if (recordings.isEmpty()) "None stored" else "${recordings.size} stored", red = true, chevron = false,
                run = { if (recordings.isNotEmpty()) confirmClear = true }),
        ), "Keeping and help"),
        Page("help", "Help and about", Icons.AutoMirrored.Outlined.HelpOutline,
            when {
                update != null -> "Update to ${update.version} is ready"
                plugin.isNotBlank() && plugin != app -> "The plugin on the PC is $plugin: versions differ"
                else -> "Version ${Updates.CURRENT_VERSION}"
            }, update != null || (plugin.isNotBlank() && plugin != app), listOf(
            Item.Custom("version", "${Updates.NAME} ${Updates.CURRENT_VERSION}", "version plugin about") {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text("${Updates.NAME} ${Updates.CURRENT_VERSION}", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                    Text(when {
                        plugin.isBlank() -> "Released together with the OBS plugin, same version number"
                        plugin == app -> "Same version as the plugin"
                        else -> "The plugin on the PC is $plugin. Install both from the same release so they match."
                    }, style = Type.support.copy(color = if (plugin.isNotBlank() && plugin != app) T.warning else T.text2))
                }
            },
            Item.Custom("update", "Check for updates", "update release new version") { UpdateRow() },
            Item.Action("walk", "The three steps: connect, listen, clip", "Show", run = { Prefs.update { it.copy(walkthroughSeen = false) } }, words = "guide help"),
            Item.Action("how", "How OBS Director works", "Open", run = { help = true }, words = "help guide"),
            Item.Info("back", "Back on Monitor", "While monitoring, Back twice stops it. Otherwise Back leaves the app, as it does anywhere on Android. To disconnect or close the app, hold the mark at the top left."),
            Item.Info("privacy", "Privacy", "Settings, clips and saved audio stay on this phone. The app talks only to the OBS PC you connect to, to GitHub to check for updates, and once to download what automatic captions need."),
            Item.Head("trouble", "If something goes wrong"),
            // everything that went wrong, and why Android ended the app, as one file to send for diagnosis
            Item.Action("logSave", "Save the log", if ("logsave" in busy) "Saving…" else dev.sharptalons.obsdirector.core.SavedFiles.where(context, dev.sharptalons.obsdirector.core.SavedFiles.LOGS), run = {
                dev.sharptalons.obsdirector.core.Busy.launch(scope, "logsave") { dev.sharptalons.obsdirector.core.AppLog.saveToPhone(context) }
            }, words = "troubleshooting"),
            Item.Action("logClear", "Clear the log", "Clear", red = true, chevron = false, run = { dev.sharptalons.obsdirector.core.AppLog.clear(); Director.toast("Log cleared.") }, words = "troubleshooting"),
        ), "Keeping and help"),
    )
    if (renaming) NameSheet(context, s.deviceName, firstTime = false, onDismiss = { renaming = false }) { name ->
        Prefs.update { it.copy(deviceName = name, nameChosen = true) }; renaming = false
    }
    if (help) HelpDialog { help = false }
    if (restore) RestoreSheet { restore = false }
    if (captions) CaptionSetupSheet { captions = false }
    if (confirmClear) ConfirmDeleteClips("all recordings and clips", recordings.flatMap { r -> r.clips.map { r.file to it.id } },
        wholeRecordings = recordings.map { it.file }.toSet(), confirmLabel = "Delete",
        title = "Delete all recordings and clips?",
        body = "Removes every recording, clip, note and saved audio from this phone. The recordings on the PC aren't touched. " +
            "A recording OBS is making now keeps going, without its clips. " +
            "Copies of your clips and notes stay in ${dev.sharptalons.obsdirector.core.SavedFiles.where(context, dev.sharptalons.obsdirector.core.SavedFiles.BACKUP)} for at least 7 days.",
        onConfirm = { val n = dev.sharptalons.obsdirector.core.ClipStore.clearAll(); Director.toast(if (n == 1) "1 recording deleted" else "$n recordings deleted") },
        onDone = { confirmClear = false },
    )
    return pages
}

/** The first page: the PC, the browser link, search, and the rows under their headings (or, while searching, what was found). */
@Composable
private fun FirstPage(pages: List<Page>, query: String, onQuery: (String) -> Unit, onConnect: () -> Unit, chosen: String?, open: (String) -> Unit) {
    val link by Director.link.collectAsState()
    val pc by Director.pc.collectAsState()
    var searchSays by remember { mutableStateOf("") }
    Column(Modifier.semantics { paneTitle = "Settings" }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (query.isBlank()) {
            ConnectionCard(link, pc, onConnect)
            val ip = pc?.ip
            if (link == LinkState.CONNECTED && !ip.isNullOrBlank()) BrowserLine(ip)
        }
        SearchPill(query, { onQuery(it.take(40)) }, "Search settings", onStatus = { searchSays = it })
        if (searchSays.isNotEmpty()) Text(searchSays, style = Type.small, modifier = Modifier.padding(start = 16.dp))
        if (query.isNotBlank()) SearchResults(pages, query)
        else Column {
            pages.forEachIndexed { i, p ->
                val headed = i == 0 || pages[i - 1].group != p.group
                if (headed) GroupHead(p.group)
                if (!headed) Box(Modifier.fillMaxWidth().padding(start = 56.dp).height(1.dp).background(T.rule))
                Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(16.dp)).background(if (chosen == p.id) T.surface else Color.Transparent)
                    .clickable(role = Role.Button) { open(p.id) }.semantics(mergeDescendants = true) { }.padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(p.icon, null, tint = T.text2, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium))
                        Text(p.summary, style = Type.support.copy(color = if (p.warn) T.warning else T.text2))
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.text2)
                }
            }
            // the foot: the version, and the notices of what the app carries
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp, start = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically) {
                Text("Version ${Updates.CURRENT_VERSION}", style = Type.support.copy(color = T.text2), modifier = Modifier.padding(vertical = 12.dp))
                Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) { open(LICENCES) }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center) { Text("Licences", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.SemiBold)) }
            }
        }
    }
}

/** What a search found, under each page's name, each changeable right there; the words found are lit. */
@Composable
private fun SearchResults(pages: List<Page>, query: String) {
    val all = pages.flatMap { p -> p.items.filter { it !is Item.Head && it !is Item.Preview }.map { SettingWords(p.id + "/" + it.id, p.title, it.label, it.value, it.words) } }
    val hits = searchSettings(all, query)
    if (hits.isEmpty()) {
        Text("No setting matches \"${query.trim()}\". Try another word, such as sound, clips or battery.", style = Type.body.copy(color = T.text2), modifier = Modifier.padding(16.dp))
        return
    }
    hits.groupBy { it.s.page }.forEach { (title, found) ->
        Text(title, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.text2), modifier = Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() })
        found.forEach { h ->
            val item = pages.first { it.title == title }.items.first { it.id == h.s.id.substringAfter('/') }
            ItemView(item, lit = h.inLabel)
        }
    }
    Text(if (hits.size == 1) "1 setting found" else "${hits.size} settings found", style = Type.body.copy(color = T.text2), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
}

/** One page: back, title, its settings with hairlines. */
@Composable
private fun PageBody(pages: List<Page>, id: String, onGo: (String) -> Unit, back: (() -> Unit)?) {
    if (id == "storage") { FilesPage(onBack = back ?: {}, onOpen = onGo); return }
    if (id == LICENCES) { LicencesPage(back); return }
    val p = pages.firstOrNull { it.id == id } ?: return
    Column(Modifier.semantics { paneTitle = p.title }) {
        PageHead(p.title, back)
        p.items.forEachIndexed { i, item ->
            if (i > 0 && !item.ownLines && !p.items[i - 1].ownLines) Box(Modifier.fillMaxWidth().height(1.dp).background(T.rule))
            ItemView(item, emptyList())
        }
    }
}

/** These stand without the hairline between rows. */
private val Item.ownLines get() = this is Item.Custom || this is Item.Head || this is Item.Preview

/** A small heading over a group of rows. */
@Composable
private fun GroupHead(text: String) {
    Text(text, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.text2),
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp, bottom = 4.dp).semantics { heading() })
}

/** A page's head: back and the title. */
@Composable
internal fun PageHead(title: String, back: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) RoundIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", T.text, back)
        Text(title, style = Type.title.copy(fontWeight = FontWeight.Normal), modifier = Modifier.padding(start = 4.dp).semantics { heading() })
    }
}

private fun lit(text: String, ranges: List<IntRange>): AnnotatedString = buildAnnotatedString {
    append(text)
    ranges.forEach { r -> if (r.last < text.length) addStyle(SpanStyle(color = T.primary), r.first, r.last + 1) }
}

@Composable
private fun ItemView(item: Item, lit: List<IntRange>) {
    val name = lit(item.label, lit)
    var sheet by remember { mutableStateOf(false) }
    when (item) {
        is Item.Toggle -> Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(item.on, role = Role.Switch, onValueChange = item.set).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                item.sub?.let { Text(it, style = Type.support.copy(color = T.text2)) }
            }
            androidx.compose.material3.Switch(item.on, null, colors = switchColors(), thumbContent = { SwitchCheck(item.on) })
        }
        is Item.Choice -> Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                item.sub?.let { Text(it, style = Type.support.copy(color = T.text2)) }
            }
            ButtonGroup(item.label, item.options, item.current, item.pick)
        }
        is Item.Sheet -> ValueRow(name, item.value, chevron = true, red = false) { sheet = true }
        is Item.Action -> ValueRow(name, item.value, item.chevron, item.red, item.run)
        is Item.Info -> ValueRow(name, item.value, chevron = false, red = false, null)
        is Item.Slider -> AmountSlider(name, item.steps.size, nearestStep(item.steps, item.at), { item.say(item.steps[it]) }, { item.pick(item.steps[it]) },
            sub = item.sub, ends = item.ends, onStep = item.onStep?.let { heard -> { i: Int -> heard(item.steps[i]) } } ?: { Feedback.mark() }, below = item.below)
        is Item.Head -> GroupHead(item.label)
        is Item.Preview -> item.draw()
        is Item.Custom -> item.draw()
    }
    if (sheet && item is Item.Sheet) ChoiceSheet(item.label, item.options, item.value.let { v -> item.options.firstOrNull { it == v } ?: if (item.id == "output" && v.startsWith("Automatic")) item.options[0] else v },
        onPick = { item.pick(it); sheet = false }, onDismiss = { sheet = false })
}

@Composable
private fun ValueRow(name: AnnotatedString, value: String, chevron: Boolean, red: Boolean, onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .semantics(mergeDescendants = true) { }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium, color = if (red) T.negative else T.text))
            if (value.isNotBlank()) Text(value, style = Type.support.copy(color = T.text2))
        }
        if (chevron && onClick != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.text2)
    }
}

/**
 * A connected button group: the options side by side, the chosen one filled; long words wrap rather than being cut. A group of
 * more than four whose words would have to break (large text, a narrow phone) stands them one under the other instead.
 */
@Composable
private fun ButtonGroup(label: String, options: List<String>, current: String, onPick: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val style = Type.body.copy(fontWeight = FontWeight.SemiBold)
        // each key's room for words: its share of the row, less the gaps and its padding
        val room = (constraints.maxWidth - with(androidx.compose.ui.platform.LocalDensity.current) { ((options.size - 1) * 2 + options.size * 8).dp.roundToPx() }) / options.size
        val stacked = options.size > 4 && options.any { o -> o.split(' ').any { measurer.measure(it, style, maxLines = 1).size.width > room } }
        @Composable
        fun Key(i: Int, modifier: Modifier) {
            val o = options[i]
            val on = o == current
            val first = if (i == 0) 24.dp else 8.dp
            val last = if (i == options.lastIndex) 24.dp else 8.dp
            val shape = if (stacked) RoundedCornerShape(topStart = first, topEnd = first, bottomStart = last, bottomEnd = last)
                else RoundedCornerShape(topStart = first, bottomStart = first, topEnd = last, bottomEnd = last)
            Text(o, style = Type.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) T.onSecondaryContainer else T.text2), textAlign = TextAlign.Center,
                modifier = modifier.heightIn(min = 48.dp).clip(shape).background(if (on) T.secondaryContainer else T.surface2)
                    .selectable(on, role = Role.RadioButton) { if (!on) onPick(o) }.semantics { selected = on }.padding(horizontal = 4.dp, vertical = 12.dp).wrapContentHeight())
        }
        val group = Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = label }
        if (stacked) Column(group, verticalArrangement = Arrangement.spacedBy(2.dp)) { options.indices.forEach { Key(it, Modifier.fillMaxWidth()) } }
        else Row(group.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            options.indices.forEach { Key(it, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

/** Something to fix, in amber, with the one key that fixes it (an Android page; the row says the new state on return). */
@Composable
private fun FixCard(title: String, body: String, action: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(24.dp)).background(Tints.amber.bg).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = Tints.amber.ink))
        Text(body, style = Type.body.copy(color = T.text))
        Text(action, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onBadge),
            modifier = Modifier.padding(top = 6.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(T.warning)
                .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 22.dp).wrapContentHeight())
    }
}

/** Under the PC: the browser link, with Copy and the QR code, while connected. */
@Composable
private fun BrowserLine(ip: String) {
    val link = webLink(ip)
    val clipboard = LocalClipboardManager.current
    var copied by remember(link) { mutableStateOf(false) }
    var showQr by rememberSaveable { mutableStateOf(false) }
    // large text or a narrow screen: the two keys go under the address, which keeps the whole width
    val big = bigText()
    val words = @Composable { modifier: Modifier ->
        Column(modifier.semantics(mergeDescendants = true) { contentDescription = "Also in a browser: $link" }) {
            Text("Also in a browser", style = Type.body.copy(color = T.text2))
            Text(link.removePrefix("http://"), style = Type.body.copy(fontWeight = FontWeight.SemiBold))
        }
    }
    val keys = @Composable {
        Text(if (copied) "Copied" else "Copy", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer),
            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(T.secondaryContainer)
                .clickable(role = Role.Button, onClickLabel = "Copy the browser link") { clipboard.setText(AnnotatedString(link)); copied = true }.padding(horizontal = 16.dp).wrapContentHeight())
        Text("QR code", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer),
            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(T.secondaryContainer)
                .clickable(role = Role.Button) { showQr = true }.padding(horizontal = 16.dp).wrapContentHeight())
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 8.dp)) {
        if (big || maxWidth < 320.dp) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            words(Modifier)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { keys() }
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            words(Modifier.weight(1f))
            keys()
        }
    }
    if (showQr) QrSheet(link) { showQr = false }
}

/** Asks once before deleting something that can't come back. */
@Composable
fun ConfirmDelete(title: String, body: String, confirmLabel: String = "Delete", onConfirm: () -> Unit, onDone: () -> Unit, dismissLabel: String = "Cancel") {
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = T.surface,
        title = { Text(title, style = Type.cardTitle) },
        // (it scrolls: large text and a question about projects don't fit a short window)
        text = { Text(body, style = Type.body.copy(color = T.text2), modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDone() }) { Text(confirmLabel, color = T.negative) } },
        dismissButton = { TextButton(onClick = onDone) { Text(dismissLabel, color = T.text2) } },
    )
}

/** A short guide to the whole app, from Help and about. */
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
                HowStep("3", "Mark clips", "Tap Start clip when something good happens and End when it's over. Hold Start clip for 1 second to save the moment just gone by.")
                HowStep("4", "Use the clips", "Recordings lists each recording with its clips. Play, adjust, add a note, share, or export the list for your editor.")
                HowStep("5", "Talk to the desk", "The Desk tab is a group chat with the OBS dock and other phones. Alerts, like a full disk, show up there too.")
                HowStep("6", "Stage mode", "The masks icon at the top shows a big, dim timer and Clip button for use beside a stage.")
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done", color = T.accent) } },
    )
}

/**
 * The OBS PC as a card at the top of Settings: a "cookie" badge, the PC's name, and whether it's connected with the
 * plugin's version there. Tap it to connect, change or disconnect.
 */
@Composable
internal fun ConnectionCard(link: LinkState, pc: dev.sharptalons.obsdirector.core.FoundPc?, onConnect: () -> Unit) {
    val connected = link == LinkState.CONNECTED
    val plugin = Director.pluginVersion.ifBlank { pc?.plugin ?: "" }
    val settings by Prefs.settings.collectAsState()
    val name = when { pc != null -> pc.name.ifBlank { pc.ip }; else -> settings.lastPcName.ifBlank { "No PC yet" } }
    val line = when (link) {
        LinkState.CONNECTED -> "Connected" + if (plugin.isNotBlank()) " · plugin $plugin" else ""
        LinkState.CONNECTING -> if (Director.looking.collectAsState().value) "Looking for it…" else "Connecting…"
        LinkState.LOST -> "Connection lost · reconnecting"
        LinkState.DISCONNECTED -> "Not connected · tap to connect"
    }
    val bg = if (connected) T.primaryContainer else T.surface
    val ink = if (connected) T.onPrimaryContainer else T.text
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(bg).clickable(role = Role.Button, onClickLabel = if (connected) "Change or disconnect" else "Connect", onClick = onConnect)
            .semantics(mergeDescendants = true) { contentDescription = "OBS PC: $name. $line" }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(56.dp).clip(CookieShape(8, 0.07f)).background(if (connected) T.primary else T.raised), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.DesktopWindows, null, tint = if (connected) T.onPrimary else T.text2, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.body.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ink))
            Text(line, style = Type.body.copy(color = if (connected) ink else if (link == LinkState.LOST || link == LinkState.CONNECTING) T.warning else T.text2))
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = ink)
    }
}
