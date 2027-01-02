package dev.sharptalons.obsdirector.core

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Settings, saved on this device only. */
data class Settings(
    val deviceName: String = defaultDeviceName(),
    val lastIp: String = "",
    val lastPort: Int = 4466,
    /** A random ID for this phone, made once: OBS remembers it after someone presses Allow. */
    val deviceId: String = "",
    val lastPcName: String = "",
    /** the last PC's id from its beacon, so it is found again under another address; empty until heard */
    val lastPcId: String = "",
    /** [lastIp] is a PC this phone has really been on: it is waited for, not given up on */
    val lastPcKnown: Boolean = false,
    val connectOnOpen: Boolean = true,
    /** the person disconnected: the app doesn't connect by itself until they connect again */
    val disconnectedByChoice: Boolean = false,
    // audio
    val autoListen: Boolean = true,
    /** The volume slider, 1–100% on the loudness scale ([dev.sharptalons.obsdirector.audio.Loudness]); 50 = as OBS sends it. */
    val volumePct: Int = dev.sharptalons.obsdirector.audio.Loudness.AS_SENT,
    /** How far the mix is turned down while a clip plays, percent (80 to 100, where 100 = silent). */
    val duckPct: Int = 80,
    /** how fast the player's spectrum falls back: [dev.sharptalons.obsdirector.audio.SpectrumSpeed] by its place */
    val spectrumSpeed: Int = dev.sharptalons.obsdirector.audio.SpectrumSpeed.MEDIUM.ordinal,
    /** over how much of an octave the spectrum is averaged: [dev.sharptalons.obsdirector.audio.SpectrumAverage] by its place */
    val spectrumAverage: Int = dev.sharptalons.obsdirector.audio.SpectrumAverage.TWELFTH.ordinal,
    val keepDays: Int = 30, // 0 = forever
    /** the folder the person chose for saved files (a document tree); empty: the OBS Director folder ([SavedFiles]) */
    val filesTree: String = "",
    // clips
    val leadMinutes: Int = 1,
    val padSeconds: Int = 2,
    val askNote: Boolean = true,
    val sidecar: Boolean = true,
    /** offer every clip to the booth list as it's made (else only on Suggest to the booth) */
    val suggestAuto: Boolean = false,
    /** Mark each OBS recording "Sync when it stops" as it starts, so its AAC copy comes here (D4). */
    val syncDefault: Boolean = false,
    /** OBS recordings taken off the Recordings list on this phone (they stay on the PC). */
    val hiddenObs: Set<String> = emptySet(),
    /** The one-time tip about Back twice on Monitor has been seen. */
    val backTipSeen: Boolean = false,
    /** Clips show their tags on Recordings. */
    val showTags: Boolean = true,
    /** the app's text size on top of the phone's: [TextSize.NAMES] */
    val textSize: Int = TextSize.NORMAL,
    /** The device name was chosen (or the default kept) before the first connection. */
    val nameChosen: Boolean = false,
    /** "Clip that": how far back the one-tap clip reaches */
    val clipLastSec: Int = 30,
    /** a running clip asks "Still clipping?" after this many minutes, and again each time after (0 = never) */
    val remindMin: Int = 10,
    /** the three-step walkthrough (Connect, Listen, Clip) has been shown */
    val walkthroughSeen: Boolean = false,
    /** "Set up this phone" (the permissions) has been shown */
    val setupSeen: Boolean = false,
    // alerts
    val silenceSeconds: Int = 10, // 0 = off
    val alertClipping: Boolean = true,
    val alertRecStop: Boolean = true,
    val diskHours: Int = 2,
    val dropsPerMinute: Int = 100,
    // controls
    val holdMs: Int = 1000,
    // connection
    val autoReconnect: Boolean = true,
    val resumeListen: Boolean = true,
    // display
    val keepScreenOn: Boolean = true,
    /** Show a floating bubble with the time and a Clip button when the app is in the background. */
    val bubble: Boolean = true,
    /** Warn when the phone's battery drops below this percent; 0 = off. */
    val batteryWarn: Int = 15,
    /** Where the mix plays: "auto" (whatever the phone uses) or one output's key. */
    val outputPref: String = "auto",
    /** How strongly the phone vibrates: 0 off, 1 light, 2 medium, 3 strong. */
    val haptics: Int = 2,
    /** Tap sound volume, percent; 0 = off. */
    val touchSound: Int = 50,
    val deskPresence: Boolean = true,
    /** the full screen spectrum's controls are put away to the side */
    val spectrumControlsAway: Boolean = false,
    /** Share sends a clip's note along with it */
    val sendNote: Boolean = true,
    /** the players show the clip's captions */
    val ccOn: Boolean = false,
)

private fun defaultDeviceName(): String {
    val model = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
    return model.take(40)
}

object Prefs {
    private lateinit var sp: SharedPreferences
    private val state = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> get() = state

    fun init(context: Context) {
        sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val d = Settings()
        state.value = Settings(
            deviceName = sp.getString("deviceName", d.deviceName) ?: d.deviceName,
            lastIp = sp.getString("lastIp", "") ?: "",
            lastPort = sp.getInt("lastPort", d.lastPort),
            deviceId = sp.getString("deviceId", null) ?: java.util.UUID.randomUUID().toString().also { sp.edit().putString("deviceId", it).remove("lastPin").apply() },
            lastPcName = sp.getString("lastPcName", "") ?: "",
            lastPcId = sp.getString("lastPcId", "") ?: "",
            // from before this was noted: the three steps show only once the app has been connected
            lastPcKnown = sp.getBoolean("lastPcKnown", !sp.getString("lastIp", "").isNullOrBlank() && sp.getBoolean("walkthroughSeen", false)),
            connectOnOpen = sp.getBoolean("connectOnOpen", d.connectOnOpen),
            disconnectedByChoice = sp.getBoolean("disconnectedByChoice", false),
            autoListen = sp.getBoolean("autoListen", d.autoListen),
            // before 0.8.0 the volume was a gain of 0–3; carry it over onto the loudness scale
            volumePct = if (sp.contains("volumePct")) sp.getInt("volumePct", d.volumePct)
                else if (sp.contains("volume")) dev.sharptalons.obsdirector.audio.Loudness.fromGain(sp.getFloat("volume", 1f)) else d.volumePct,
            duckPct = sp.getInt("duckPct", d.duckPct).coerceIn(80, 100),
            spectrumSpeed = sp.getInt("spectrumSpeed", d.spectrumSpeed),
            spectrumAverage = sp.getInt("spectrumAverage", d.spectrumAverage),
            keepDays = sp.getInt("keepDays", d.keepDays),
            filesTree = sp.getString("filesTree", "") ?: "",
            leadMinutes = sp.getInt("leadMinutes", d.leadMinutes),
            padSeconds = sp.getInt("padSeconds", d.padSeconds),
            askNote = sp.getBoolean("askNote", d.askNote),
            sidecar = sp.getBoolean("sidecar", d.sidecar),
            suggestAuto = sp.getBoolean("suggestAuto", d.suggestAuto),
            silenceSeconds = sp.getInt("silenceSeconds", d.silenceSeconds),
            alertClipping = sp.getBoolean("alertClipping", d.alertClipping),
            alertRecStop = sp.getBoolean("alertRecStop", d.alertRecStop),
            // 0.9.3's "Save the sound when OBS stops" carries over
            syncDefault = sp.getBoolean("syncDefault", sp.getBoolean("autoSaveAac", d.syncDefault)),
            hiddenObs = sp.getStringSet("hiddenObs", null)?.toSet() ?: d.hiddenObs,
            backTipSeen = sp.getBoolean("backTipSeen", d.backTipSeen),
            showTags = sp.getBoolean("showTags", d.showTags),
            textSize = sp.getInt("textSize", d.textSize).coerceIn(TextSize.FACTORS.indices),
            // a phone that has connected before has a name it already uses: don't ask it again
            nameChosen = sp.getBoolean("nameChosen", !sp.getString("lastIp", "").isNullOrBlank()),
            clipLastSec = sp.getInt("clipLastSec", d.clipLastSec),
            remindMin = sp.getInt("remindMin", d.remindMin),
            walkthroughSeen = sp.getBoolean("walkthroughSeen", d.walkthroughSeen),
            setupSeen = sp.getBoolean("setupSeen", d.setupSeen),
            diskHours = sp.getInt("diskHours", d.diskHours),
            dropsPerMinute = sp.getInt("dropsPerMinute", d.dropsPerMinute),
            holdMs = sp.getInt("holdMs", d.holdMs).coerceAtLeast(1000),  // 0.5 s is no longer offered
            autoReconnect = sp.getBoolean("autoReconnect", d.autoReconnect),
            resumeListen = sp.getBoolean("resumeListen", d.resumeListen),
            keepScreenOn = sp.getBoolean("keepScreenOn", d.keepScreenOn),
            bubble = sp.getBoolean("bubble", d.bubble),
            batteryWarn = sp.getInt("batteryWarn", d.batteryWarn),
            outputPref = sp.getString("outputPref", d.outputPref) ?: d.outputPref,
            haptics = sp.getInt("haptics", d.haptics),
            touchSound = sp.getInt("touchSound", d.touchSound),
            deskPresence = sp.getBoolean("deskPresence", d.deskPresence),
            spectrumControlsAway = sp.getBoolean("spectrumControlsAway", d.spectrumControlsAway),
            sendNote = sp.getBoolean("sendNote", d.sendNote),
            ccOn = sp.getBoolean("ccOn", d.ccOn),
        )
    }

    fun update(change: (Settings) -> Settings) {
        val s = change(state.value)
        state.value = s
        sp.edit().apply {
            putString("deviceName", s.deviceName)
            putString("lastIp", s.lastIp)
            putInt("lastPort", s.lastPort)
            putString("deviceId", s.deviceId)
            putString("lastPcName", s.lastPcName)
            putString("lastPcId", s.lastPcId)
            putBoolean("lastPcKnown", s.lastPcKnown)
            putBoolean("connectOnOpen", s.connectOnOpen)
            putBoolean("disconnectedByChoice", s.disconnectedByChoice)
            putBoolean("autoListen", s.autoListen)
            putInt("volumePct", s.volumePct)
            putInt("duckPct", s.duckPct)
            putInt("spectrumSpeed", s.spectrumSpeed)
            putInt("spectrumAverage", s.spectrumAverage)
            putInt("keepDays", s.keepDays)
            putString("filesTree", s.filesTree)
            putInt("leadMinutes", s.leadMinutes)
            putInt("padSeconds", s.padSeconds)
            putBoolean("askNote", s.askNote)
            putBoolean("sidecar", s.sidecar)
            putBoolean("suggestAuto", s.suggestAuto)
            putInt("silenceSeconds", s.silenceSeconds)
            putBoolean("alertClipping", s.alertClipping)
            putBoolean("alertRecStop", s.alertRecStop)
            putBoolean("syncDefault", s.syncDefault)
            putStringSet("hiddenObs", s.hiddenObs)
            putBoolean("backTipSeen", s.backTipSeen)
            // Recordings is one list since 0.30: the old layout choice ("recordingsView") is left unread
            putBoolean("showTags", s.showTags)
            putInt("textSize", s.textSize)
            putBoolean("nameChosen", s.nameChosen)
            putInt("clipLastSec", s.clipLastSec)
            putInt("remindMin", s.remindMin)
            putBoolean("walkthroughSeen", s.walkthroughSeen)
            putBoolean("setupSeen", s.setupSeen)
            putInt("diskHours", s.diskHours)
            putInt("dropsPerMinute", s.dropsPerMinute)
            putInt("holdMs", s.holdMs)
            putBoolean("autoReconnect", s.autoReconnect)
            putBoolean("resumeListen", s.resumeListen)
            putBoolean("keepScreenOn", s.keepScreenOn)
            putBoolean("bubble", s.bubble)
            putInt("batteryWarn", s.batteryWarn)
            putString("outputPref", s.outputPref)
            putInt("haptics", s.haptics)
            putInt("touchSound", s.touchSound)
            putBoolean("deskPresence", s.deskPresence)
            putBoolean("spectrumControlsAway", s.spectrumControlsAway)
            putBoolean("sendNote", s.sendNote)
            putBoolean("ccOn", s.ccOn)
        }.apply()
    }
}
