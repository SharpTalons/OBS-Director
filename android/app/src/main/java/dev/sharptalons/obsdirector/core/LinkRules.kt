package dev.sharptalons.obsdirector.core

/** The choices behind connecting by itself, apart from Android so they can be checked. */

/** Is the app's coming to the front a reason to connect? [again]: looking was stopped when it left. */
internal fun connectsByItself(s: Settings, again: Boolean, refused: Boolean): Boolean =
    (again || s.connectOnOpen) && !s.disconnectedByChoice && s.lastPcKnown && s.lastIp.isNotBlank() && !refused

/** The PC this phone was on last: told by its beacon's id where both have one, else by the address. */
internal fun isLastPc(s: Settings, id: String, ip: String): Boolean =
    if (id.isNotBlank() && s.lastPcId.isNotBlank()) id == s.lastPcId else ip == s.lastIp

/**
 * May the "Connection lost" alarm wait for whoever answers next? Only when the PC closed the connection itself, as OBS
 * closing or opening does, the app is going to try again, and no take or clip is at stake.
 */
internal fun alarmCanWait(orderly: Boolean, autoReconnect: Boolean, clipRunning: Boolean, recording: Boolean): Boolean =
    orderly && autoReconnect && !clipRunning && !recording
