package dev.sharptalons.obsdirector.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.update.UpdateController as vm
import dev.sharptalons.obsdirector.update.Updates

/**
 * Update (box 16), mounted once over the whole app by AppShell: the new version and the one installed, its size when
 * GitHub gives it, and what Android will ask. Update downloads it with the progress in the same sheet, then opens
 * Android's installer; a failure says why in the sheet and offers Try again. Ignore stops asking for this version
 * (Settings still offers it); Back or ✕ asks again next start. While it downloads the sheet stays.
 */
@Composable
fun UpdateSheet(u: Updates.Release) {
    val prog = vm.updateProgress
    val err = vm.updateError
    BoxSheet("${Updates.NAME} ${u.version} is ready", "You have ${Updates.CURRENT_VERSION}", onClose = { vm.updatePrompt = false }, closable = prog == null,
        main = when {
            prog != null -> BoxKey("Downloading… ${(prog * 100).toInt()}%", progress = prog) {}
            err != null -> BoxKey("Try again", Icons.Outlined.Refresh) { vm.installUpdate() }
            else -> BoxKey("Update", Icons.Outlined.SystemUpdate) { vm.installUpdate() }
        },
        second = if (prog == null) BoxKey("Ignore this version") { vm.ignoreUpdate() } else null) {
        // the release's own notes aren't fetched by the app, so none are shown
        Text((if (u.apkBytes > 0) "${(u.apkBytes + 500_000) / 1_000_000} MB. " else "") +
            "Android asks you to install it. Your clips, saved session audio, paired PC and settings stay.", style = Type.bodyLarge)
        err?.let { BoxError(it) }
    }
}

/** The update row of Settings › Help and about: the installed version, what the last check found, and one action. */
@Composable
fun UpdateRow() {
    val u = vm.update
    val prog = vm.updateProgress
    val context = LocalContext.current
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(if (u != null) "Version ${u.version} is ready" else "Updates", style = Type.body.copy(color = if (u != null) T.accent else T.text, fontWeight = FontWeight.Medium))
                Text(
                    when {
                        prog != null -> "Downloading ${u?.version ?: "the update"}… ${(prog * 100).toInt()}%"
                        // why the last download failed, in place (not only a toast)
                        vm.updateError != null -> vm.updateError!!
                        vm.updateStatus != null -> vm.updateStatus!!
                        else -> "New versions are checked on GitHub each time ${Updates.NAME} opens. Nothing about you or your phone is sent."
                    },
                    style = if (prog == null && vm.updateError != null) Type.small.copy(color = T.negative) else Type.small,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            when {
                prog != null -> OutlineButton("Downloading", Icons.Outlined.SystemUpdate, enabled = false, height = 34.dp) {}
                u != null -> PrimaryButton("Update to ${u.version}", Icons.Outlined.SystemUpdate, height = 34.dp) { vm.installUpdate() }
                else -> OutlineButton(if (vm.updateChecking) "Checking…" else "Check for updates", Icons.Outlined.Refresh, enabled = !vm.updateChecking, height = 34.dp) {
                    vm.checkForUpdates(manual = true)
                }
            }
        }
        HorizontalDivider(color = T.rule)
        SettingRow("Release page") {
            OutlineButton("Open", Icons.AutoMirrored.Outlined.OpenInNew, height = 34.dp) {
                dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, Intent(Intent.ACTION_VIEW, Uri.parse(u?.page ?: "https://github.com/${Updates.RELEASES_REPO}/releases/latest")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
