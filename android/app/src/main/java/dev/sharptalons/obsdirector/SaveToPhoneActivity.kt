package dev.sharptalons.obsdirector

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import dev.sharptalons.obsdirector.core.AppLog
import dev.sharptalons.obsdirector.core.ShareOut

/**
 * "Save to phone" in the share sheet. It has no screen: it copies the shared file into the phone's
 * storage, says where, and closes. It takes only this app's own shared files.
 */
class SaveToPhoneActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val name = intent.getStringExtra(ShareOut.EXTRA_NAME)
        val mime = intent.type ?: "application/octet-stream"
        if (uri == null || name == null || uri.authority != "$packageName.share") { finish(); return }
        val app = applicationContext
        Thread {
            val ok = ShareOut.saveToPhone(app, uri, name, mime)
            if (!ok) AppLog.w("share", "Couldn't save $name to the phone.")
            runOnUiThread {
                Toast.makeText(app, if (ok) "Saved to ${ShareOut.placeFor(mime, name)}" else "Couldn't save it to the phone", Toast.LENGTH_LONG).show()
            }
        }.start()
        finish()
    }
}
