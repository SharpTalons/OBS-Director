package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.core.ShareMake
import dev.sharptalons.obsdirector.core.SharePlan
import dev.sharptalons.obsdirector.core.StudioExport

/** The page while a video is made to share, over everything; Back is "Carry on in the background". */
@Composable
internal fun ShareProgressHost() {
    val watching by ShareMake.watching.collectAsState()
    val jobs by ShareMake.jobs.collectAsState()
    val job = jobs.firstOrNull { it.id == watching } ?: return
    val page: @Composable () -> Unit = { ShareProgressPage(job, { ShareMake.watching.value = null }, { ShareMake.cancel(job.id) }) }
    if (PickSheetInline.on) page()
    else Dialog(onDismissRequest = { ShareMake.watching.value = null }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { page() }
}

@Composable
internal fun ShareProgressPage(job: ShareMake.Job, onAway: () -> Unit, onCancel: () -> Unit) {
    val s = job.spec
    val left = SharePlan.leftWords(job.percent, System.currentTimeMillis() - job.startedAt)
    Column(Modifier.fillMaxSize().background(T.ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PageHead(if (s.save) "Getting it ready to save" else "Getting it ready to share", null, onAway)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(22.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                rememberFrame(s.thumb, 0)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
                Text(if (job.working) "${job.percent}%" else "Waiting", style = Type.display.copy(fontSize = 44.sp, lineHeight = 52.sp, fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f))
                Text(left, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.End)
            }
            LinearProgressIndicator(progress = { job.percent / 100f }, modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                color = T.primary, trackColor = T.raised, gapSize = 0.dp, drawStopIndicator = {})
            Row(Modifier.fillMaxWidth()) {
                Text("${StudioExport.sizeLabel(s.bytes * job.percent / 100)} of about ${StudioExport.sizeLabel(s.bytes)}", style = Type.meta.copy(color = T.text2), modifier = Modifier.weight(1f))
                Text(s.size, style = Type.meta.copy(color = T.text2))
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface).padding(18.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Making the ${s.size} video", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.semantics { heading() })
                Text(if (s.save) "It is saved to this phone by itself when it reaches 100%."
                    else "Your apps open by themselves when it reaches 100%. The app you choose then shows its own sending.", style = Type.body.copy(color = T.text2))
            }
        }
        val cancel: @Composable (Modifier) -> Unit = { m -> PageKey("Cancel", false, m, onCancel) }
        val away: @Composable (Modifier) -> Unit = { m -> PageKey("Carry on in the background", true, m, onAway) }
        if (bigText()) Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { away(Modifier.fillMaxWidth()); cancel(Modifier.fillMaxWidth()) }
        else Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { cancel(Modifier.weight(1f)); away(Modifier.weight(1f)) }
    }
}

@Composable
private fun PageKey(label: String, main: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(if (main) T.primary else T.secondaryContainer)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = if (main) T.onPrimary else T.onSecondaryContainer), textAlign = TextAlign.Center)
    }
}
