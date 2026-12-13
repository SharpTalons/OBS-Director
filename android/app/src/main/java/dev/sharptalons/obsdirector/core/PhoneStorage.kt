package dev.sharptalons.obsdirector.core

import android.content.Context
import android.os.StatFs

/** How much room is left on this phone, as opposed to the PC's disk that Monitor already shows. */
object PhoneStorage {
    data class Space(val freeBytes: Long, val totalBytes: Long) {
        val usedFraction: Float get() = if (totalBytes <= 0) 0f else (1f - freeBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        /** under 1 GB: clips and saved sound may soon have nowhere to go */
        val low: Boolean get() = freeBytes < (1L shl 30)
        val veryLow: Boolean get() = freeBytes < (300L shl 20)
    }

    fun read(context: Context): Space = runCatching {
        val st = StatFs(context.filesDir.path)
        Space(st.availableBytes, st.totalBytes)
    }.getOrDefault(Space(0, 0))

    fun text(bytes: Long): String = when {
        bytes >= (10L shl 30) -> "%.0f GB".format(bytes / 1073741824.0)
        bytes >= (1L shl 30) -> "%.1f GB".format(bytes / 1073741824.0)
        else -> "${bytes shr 20} MB"
    }
}
