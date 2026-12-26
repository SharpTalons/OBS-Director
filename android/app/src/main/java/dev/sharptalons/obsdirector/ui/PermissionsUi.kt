package dev.sharptalons.obsdirector.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sharptalons.obsdirector.MainIntents
import dev.sharptalons.obsdirector.core.AppLog
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.FolderMove
import dev.sharptalons.obsdirector.core.Need
import dev.sharptalons.obsdirector.core.Permissions
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.nextNeed
import dev.sharptalons.obsdirector.core.setupKey
import kotlinx.coroutines.delay

/** What a screen needs to show the permissions and ask for them. */
internal class PermissionAsk(
    val needs: List<Need>,
    val allowed: Set<Need>,
    /** asked for, and come back without it */
    val refused: Set<Need>,
    /** an "Allow all" run has ended */
    val ran: Boolean,
    /** what the last one asked for came to, for a screen reader */
    val said: String,
    val ask: (Need) -> Unit,
    val askAll: () -> Unit,
    val appInfo: () -> Unit,
)

private fun appPage(context: Context, action: String) = Intent(action, ("package:" + context.packageName).toUri())

/**
 * Asks for permissions one at a time, with Android's own box or page for each. "Allow all" goes on to the next by itself
 * once the person is back, asking each at most once. All of it is saved state, so it carries on when the window is made
 * again (a turn of the phone, or Android starting the app afresh after a change of access).
 */
@Composable
internal fun rememberPermissionAsk(): PermissionAsk {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val needs = remember { Permissions.needs(context) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    var allowed by remember { mutableStateOf(Permissions.allowedOf(context, needs)) }

    var running by rememberSaveable { mutableStateOf(false) }
    var ran by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(listOf<String>()) }
    var refused by rememberSaveable { mutableStateOf(listOf<String>()) }
    /** the one whose box or page is up; "" none */
    var waiting by rememberSaveable { mutableStateOf("") }
    /** the app has been behind that box or page */
    var left by rememberSaveable { mutableStateOf(false) }
    /** Android won't show its box for this one any more: the app's own page is next */
    var toAppPage by rememberSaveable { mutableStateOf("") }
    var said by rememberSaveable { mutableStateOf("") }
    /** how many have come back: a run goes on by this, as one can answer before the screen has seen it asked */
    var answered by rememberSaveable { mutableIntStateOf(0) }
    var rationaleBefore by rememberSaveable { mutableStateOf(false) }
    var askedAt by rememberSaveable { mutableLongStateOf(0L) }
    val memory = remember { context.getSharedPreferences("permissions", Context.MODE_PRIVATE) }

    fun finish() {
        val need = Need.entries.firstOrNull { it.name == waiting } ?: return
        waiting = ""
        toAppPage = ""
        answered++
        allowed = Permissions.allowedOf(context, needs)
        val ok = need in allowed
        refused = if (ok) refused - need.name else (refused - need.name) + need.name
        said = need.title + if (ok) ": allowed" else ": not allowed"
        if (ok && need == Need.FILES) FolderMove.look(context)
    }

    fun page(intent: Intent, open: (Intent) -> Unit, fallback: Intent? = null) {
        MainIntents.leavingOnPurpose = true
        left = false
        try { open(intent) }
        catch (e: Exception) {
            try { open(fallback ?: throw e) }
            catch (e2: Exception) {
                AppLog.w("permissions", "Couldn't open Android's page: ${e2.message}")
                MainIntents.leavingOnPurpose = false
                Director.toast("Couldn't open that page. Allow it in Android's settings for OBS Director.")
                finish()
            }
        }
    }

    val pages = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { finish() }
    val box = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // the box doesn't stop the app, so nothing else takes this back
        MainIntents.leavingOnPurpose = false
        val permission = permissionOf(Need.entries.firstOrNull { it.name == waiting })
        if (!ok && permission != null && activity != null) {
            val rationale = ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
            if (rationale) memory.edit().putBoolean(permission, true).apply()
            // answered at once with nothing to explain: Android showed no box
            if (!rationale && !rationaleBefore && SystemClock.elapsedRealtime() - askedAt < 500) { toAppPage = waiting; return@rememberLauncherForActivityResult }
        }
        finish()
    }

    fun launch(need: Need) {
        waiting = need.name
        left = false
        val permission = permissionOf(need)
        when {
            permission != null -> {
                val rationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
                val granted = context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
                when {
                    // allowed, but notifications are switched off for the app
                    granted -> page(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName), pages::launch)
                    // refused twice: Android asks no more
                    memory.getBoolean(permission, false) && !rationale -> page(appPage(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS), pages::launch)
                    else -> {
                        rationaleBefore = rationale
                        askedAt = SystemClock.elapsedRealtime()
                        MainIntents.leavingOnPurpose = true
                        box.launch(permission)
                    }
                }
            }
            need == Need.FILES -> page(appPage(context, Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION), pages::launch,
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            need == Need.BACKGROUND -> page(
                // already allowed (the Settings row): the list, to change it
                if (Permissions.allowed(context, need)) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                else appPage(context, @Suppress("BatteryLife") Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS),
                pages::launch, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            need == Need.OVERLAY -> page(appPage(context, Settings.ACTION_MANAGE_OVERLAY_PERMISSION), pages::launch)
            else -> page(appPage(context, Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES), pages::launch)
        }
    }

    LaunchedEffect(resumed) { if (resumed) allowed = Permissions.allowedOf(context, needs) }
    // a box or page that came back without an answer (Android restarted the app behind it, say)
    LaunchedEffect(resumed, waiting) {
        if (waiting.isEmpty()) return@LaunchedEffect
        if (!resumed) left = true
        else if (left && toAppPage.isEmpty()) { delay(1000); finish() }
    }
    LaunchedEffect(resumed, toAppPage) {
        if (resumed && toAppPage.isNotEmpty()) { toAppPage = ""; page(appPage(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS), pages::launch) }
    }
    // the next of a run opens only once the app is in front again
    LaunchedEffect(running, waiting, resumed, answered) {
        if (!running || waiting.isNotEmpty() || !resumed) return@LaunchedEffect
        allowed = Permissions.allowedOf(context, needs)
        val next = nextNeed(needs, allowed, asked.map { Need.valueOf(it) }.toSet())
        if (next == null) { running = false; ran = true }
        else { asked = asked + next.name; launch(next) }
    }

    return PermissionAsk(needs, allowed, refused.map { Need.valueOf(it) }.toSet(), ran, said,
        ask = { if (waiting.isEmpty()) launch(it) },
        askAll = { if (waiting.isEmpty()) { asked = emptyList(); running = true } },
        appInfo = {
            MainIntents.openElsewhere(context, appPage(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS))
        })
}

/** The permission Android asks for with its own box; null when it has a page of its own instead. */
private fun permissionOf(need: Need?): String? = when {
    need == Need.NOTIFICATIONS && Build.VERSION.SDK_INT >= 33 -> Manifest.permission.POST_NOTIFICATIONS
    need == Need.MIC -> Manifest.permission.RECORD_AUDIO
    need == Need.FILES && Build.VERSION.SDK_INT < 30 -> Manifest.permission.WRITE_EXTERNAL_STORAGE
    else -> null
}

private fun iconOf(need: Need): ImageVector = when (need) {
    Need.FILES -> Icons.Outlined.Folder
    Need.NOTIFICATIONS -> Icons.Outlined.NotificationsNone
    Need.BACKGROUND -> Icons.Outlined.BatterySaver
    Need.OVERLAY -> Icons.Outlined.Layers
    Need.MIC -> Icons.Outlined.Mic
    Need.UPDATES -> Icons.Outlined.SystemUpdate
}

/** One permission: icon, name, why, and Allow or a tick. The whole row is one thing to a screen reader, and one tap. */
@Composable
internal fun PermissionRow(need: Need, ask: PermissionAsk, edge: Dp = 16.dp) {
    val on = need in ask.allowed
    val refused = !on && need in ask.refused
    val chosen = Prefs.settings.collectAsState().value.filesTree.isNotEmpty()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // large text or a narrow phone: the key goes under the words, so neither is squeezed
        val under = LocalDensity.current.fontScale >= 1.3f || maxWidth < 320.dp
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 72.dp)
                    .then(if (on) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Allow") { ask.ask(need) })
                    .semantics(mergeDescendants = true) { stateDescription = if (on) "Allowed" else "Not allowed" }
                    .padding(horizontal = edge, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(iconOf(need), null, tint = T.text2, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(need.title, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                    Text(need.why, style = Type.support.copy(color = T.text2))
                    // with a folder of the person's own, files don't go to Download
                    if (refused) Text(if (need == Need.FILES && chosen) "Files still go to the folder you chose." else need.without,
                        style = Type.support.copy(color = T.warning))
                    if (under) Box(Modifier.padding(top = 8.dp)) { RowState(on) }
                }
                if (!under) Box(Modifier.align(Alignment.CenterVertically)) { RowState(on) }
            }
            if (refused && need == Need.OVERLAY && Build.VERSION.SDK_INT >= 33) Column(Modifier.padding(start = edge + 38.dp, end = edge, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Greyed out? Open App info, ⋮, Allow restricted settings.", style = Type.support.copy(color = T.text2))
                Text("App info", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer),
                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(T.secondaryContainer)
                        .clickable(role = Role.Button, onClick = ask.appInfo).padding(horizontal = 18.dp).wrapContentHeight())
            }
        }
    }
}

/** "Allow" as a key, or the tick. The row says the state itself, so these words are only seen. */
@Composable
private fun RowState(on: Boolean) {
    if (on) Row(Modifier.heightIn(min = 40.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Outlined.CheckCircle, null, tint = T.positive, modifier = Modifier.size(20.dp))
        Text("Allowed", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.positive))
    } else Text("Allow", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer),
        modifier = Modifier.clearAndSetSemantics { }.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(T.secondaryContainer)
            .padding(horizontal = 18.dp).wrapContentHeight())
}

/** Says what came back, to a screen reader. */
@Composable
internal fun SaidOnReturn(ask: PermissionAsk) {
    if (ask.said.isNotEmpty()) Box(Modifier.size(1.dp).semantics { liveRegion = LiveRegionMode.Polite; contentDescription = ask.said })
}

/** "Set up this phone": every permission the app needs, allowed once. Shown before anything else the first time. */
@Composable
internal fun SetupScreen(onDone: () -> Unit) {
    val ask = rememberPermissionAsk()
    BackHandler(onBack = onDone)
    Column(Modifier.fillMaxSize().background(T.ground).windowInsetsPadding(WindowInsets.safeDrawing).semantics { paneTitle = "Set up this phone" },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 16.dp)) {
                Text("Set up this phone", style = Type.display, modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() })
                Text("Allow these once, so everything in OBS Director works.", style = Type.bodyLarge.copy(color = T.text2),
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 20.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface)) {
                    ask.needs.forEachIndexed { i, need ->
                        if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 54.dp).height(1.dp).background(T.rule))
                        PermissionRow(need, ask)
                    }
                }
                SaidOnReturn(ask)
            }
            Messages(Modifier.align(Alignment.BottomCenter))
        }
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
            val key = setupKey(ask.needs, ask.allowed, ask.ran)
            Text(key, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimary), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(T.primary)
                    .clickable(role = Role.Button) { if (key == "Continue") onDone() else ask.askAll() }.padding(horizontal = 16.dp, vertical = 8.dp).wrapContentHeight())
            // once Continue is there it would say the same
            if (key != "Continue") Text("Not now", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onDone).wrapContentHeight())
        }
    }
}
