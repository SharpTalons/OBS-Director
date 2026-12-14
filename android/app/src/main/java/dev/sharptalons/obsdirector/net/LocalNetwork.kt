package dev.sharptalons.obsdirector.net

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Android 17 asks the person before an app may talk to devices on the local network, and the OBS
 * PC is one. Without "Nearby devices" allowed, finding the PC and connecting to it fail, so the app
 * asks when it opens, and the connect dialog says why and offers the question again. Older
 * Android versions don't ask, so it always counts as allowed there.
 */
object LocalNetwork {
    // the name as a string: Manifest has it only from Android 17, and older phones never ask for it
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    const val WHY = "Android needs your OK before this app can find the OBS PC and talk to it on this Wi-Fi."

    private val state = MutableStateFlow(true)
    /** The app may use the local network (always, before Android 17). */
    val allowed: StateFlow<Boolean> get() = state

    /** Android asks for local network access on this phone (Android 17 and later). */
    val asked: Boolean get() = Build.VERSION.SDK_INT >= 37

    /** Reads the permission again: after the question, and whenever the app comes back to the front. */
    fun refresh(context: Context) {
        state.value = !asked || ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED
    }
}
