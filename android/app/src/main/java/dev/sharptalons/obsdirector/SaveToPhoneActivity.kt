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
        val clip = intent.getStringExtra(ShareOut.EXTRA_CLIP)
        val cut = intent.getStringExtra(ShareOut.EXTRA_CUT).orEmpty()
        if (uri == null || name == null || uri.authority != "$packageName.share") { finish(); return }
        val app = applicationContext
        Thread {
            val saved = ShareOut.saveToPhone(app, uri, name, mime, clip, cut)
            if (saved == null) AppLog.w("share", "Couldn't save $name to the phone.")
            runOnUiThread {
                Toast.makeText(app, if (saved != null) "Saved to $saved" else "Couldn't save it to the phone", Toast.LENGTH_LONG).show()
            }
        }.start()
        finish()
    }
}
