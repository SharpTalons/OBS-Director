package dev.sharptalons.obsdirector.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationManagerCompat

/** Each permission the person has to give, in the order they are asked: its name, one line on why, and what stops without it. */
enum class Need(val title: String, val why: String, val without: String) {
    FILES("One folder for your files", "Keeps videos, clips and lists in one OBS Director folder on this phone.",
        "Files go to Download › OBS Director instead."),
    NOTIFICATIONS("Notifications", "Alerts from the booth, and the controls while you listen.",
        "No alerts, and no controls in the notification shade."),
    BACKGROUND("Run in the background", "Listening keeps going while the screen is off.",
        "Android may stop listening while the screen is off."),
    OVERLAY("Show over other apps", "The small bubble with Clip, while you are in another app.",
        "No bubble while you are in another app."),
    MIC("Microphone", "Speak a note instead of typing it.", "Voice notes don't work. Typing does."),
    UPDATES("Install updates", "New versions install from inside the app.",
        "A new version can't install until this is allowed."),
}

/** The rows a phone on Android [sdk] has; [voice] is whether it can turn speech into text at all. */
fun needsFor(sdk: Int, voice: Boolean): List<Need> =
    Need.entries.filter { (it != Need.NOTIFICATIONS || sdk >= 33) && (it != Need.MIC || voice) }

/** "Allow all": the next to ask for, never one already allowed or already asked in this run; null ends the run. */
fun nextNeed(needs: List<Need>, allowed: Set<Need>, asked: Set<Need>): Need? = needs.firstOrNull { it !in allowed && it !in asked }

/** The words on the main key: nothing left to ask, or a run has ended, and it only goes on. */
fun setupKey(needs: List<Need>, allowed: Set<Need>, ran: Boolean): String = if (ran || allowed.containsAll(needs)) "Continue" else "Allow all"

/** Settings' line: "All allowed" or "2 not allowed". */
fun allowedLine(needs: List<Need>, allowed: Set<Need>): String = needs.count { it !in allowed }.let { if (it == 0) "All allowed" else "$it not allowed" }

object Permissions {
    fun needs(context: Context): List<Need> =
        needsFor(Build.VERSION.SDK_INT, runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false))

    fun allowed(context: Context, need: Need): Boolean = runCatching {
        fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        when (need) {
            Need.FILES -> SavedFiles.hasAccess(context)
            Need.NOTIFICATIONS -> (Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS)) &&
                NotificationManagerCompat.from(context).areNotificationsEnabled()
            Need.BACKGROUND -> context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
            Need.OVERLAY -> Settings.canDrawOverlays(context)
            Need.MIC -> has(Manifest.permission.RECORD_AUDIO)
            Need.UPDATES -> context.packageManager.canRequestPackageInstalls()
        }
    }.getOrDefault(false)

    fun allowedOf(context: Context, needs: List<Need>): Set<Need> = needs.filter { allowed(context, it) }.toSet()
}
