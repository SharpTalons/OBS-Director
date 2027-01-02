package dev.sharptalons.obsdirector.core

/** What the page's keys ask of the app: each is something the app already does elsewhere. */
interface WorkApp {
    fun extract(file: String, clipId: String)
    /** "obs file|clip id": a video that didn't come, and one that waits for room */
    fun sendFailed(key: String): Boolean
    fun sendNeedsRoom(key: String): Boolean
    fun sendAgain(key: String)
    fun lookForRoom()
    /** asks for the clip's finished video again; false when the PC hasn't got one to give */
    fun fetch(file: String, clipId: String, name: String): Boolean
    fun stopSend(key: String)
    fun syncAgain(file: String)
    fun syncStop(file: String)
    fun save(file: String)
    fun saveStop(file: String)
    fun lineUp(file: String)
    fun captionsAgain(clipId: String)
    fun captionsNow(clipId: String)
    fun captionsNext(clipId: String)
    fun captionsStop(clipId: String)
    /** a clip's second language: asked for again (fetching what it needs), "Translate now", Cancel */
    fun translateAgain(clipId: String, lang: String)
    fun translateNow(clipId: String, lang: String)
    fun translateStop(clipId: String, lang: String)
    fun download(pack: String)
    fun downloadStop(pack: String)
    fun sendList(file: String)
    /** a video being made to share */
    fun shareStop(id: String) {}
    fun say(words: String)
}

/** Which of those a key on a row is. */
class WorkKeys(private val app: WorkApp) {
    private val Task.sendKey get() = "$file|$clipId"
    private val Task.pack get() = id.substringAfter("dl:")
    private val Task.lang get() = id.substringAfter('|')

    /** Try again or Do it. */
    fun again(t: Task) {
        when (t.kind) {
            WorkKind.EXTRACT -> app.extract(t.file, t.clipId)
            WorkKind.SEND -> when {
                app.sendFailed(t.sendKey) -> app.sendAgain(t.sendKey)
                app.sendNeedsRoom(t.sendKey) -> app.lookForRoom()
                // a failure from before the app was closed
                else -> if (!app.fetch(t.file, t.clipId, t.name)) app.say("Connect to the PC first.")
            }
            WorkKind.SYNC -> app.syncAgain(t.file)
            WorkKind.SAVE -> app.save(t.file)
            WorkKind.LINE_UP -> app.lineUp(t.file)
            WorkKind.CAPTIONS -> app.captionsAgain(t.clipId)
            WorkKind.TRANSLATE -> app.translateAgain(t.clipId, t.lang)
            WorkKind.DOWNLOAD -> app.download(t.pack)
            WorkKind.LIST -> app.sendList(t.file)
            else -> {}
        }
    }

    fun cancel(t: Task) {
        when (t.kind) {
            WorkKind.SHARE -> app.shareStop(t.id.removePrefix("share:"))
            WorkKind.SEND -> app.stopSend(t.sendKey)
            WorkKind.SYNC -> app.syncStop(t.file)
            WorkKind.SAVE -> app.saveStop(t.file)
            WorkKind.CAPTIONS -> app.captionsStop(t.clipId)
            WorkKind.TRANSLATE -> app.translateStop(t.clipId, t.lang)
            WorkKind.DOWNLOAD -> app.downloadStop(t.pack)
            else -> {}
        }
    }

    fun generateNow(t: Task) = if (t.kind == WorkKind.TRANSLATE) app.translateNow(t.clipId, t.lang) else app.captionsNow(t.clipId)
    fun doNext(t: Task) = app.captionsNext(t.clipId)
}
