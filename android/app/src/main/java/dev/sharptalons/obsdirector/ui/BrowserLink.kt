package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** The browser version's address on the OBS PC: the plugin serves it on this port. */
const val WEB_PORT = 4470

fun webLink(ip: String) = "http://$ip:$WEB_PORT"

/** The QR code's squares for text, with the quiet border of 4 around them. */
fun qrMatrix(text: String): BitMatrix =
    QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 4))

/**
 * The browser link as a QR code (box 12), from Settings: another phone scans it and opens OBS Director in its browser.
 * Copy puts the address on the clipboard; Share sends it on with Android's share sheet.
 */
@Composable
fun QrSheet(link: String, onDone: () -> Unit) {
    val m = remember(link) { qrMatrix(link) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember(link) { mutableStateOf(false) }
    BoxSheet("Scan to connect", "Point another phone's camera at this, then tap the link.", onClose = onDone, closeName = "Close the QR code",
        foot = {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QrKey(if (copied) "Copied" else "Copy", Icons.Outlined.ContentCopy, "Copy the browser link", Modifier.weight(1f)) {
                    clipboard.setText(AnnotatedString(link)); copied = true
                }
                QrKey("Share", Icons.Outlined.Share, "Share the browser link", Modifier.weight(1f)) {
                    dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link), "Share the link"))
                }
            }
        }) {
        Canvas(Modifier.align(Alignment.CenterHorizontally).size(260.dp).clip(RoundedCornerShape(24.dp)).background(Color.White)
            .semantics { contentDescription = "QR code for $link" }) {
            val cell = size.width / m.width
            for (y in 0 until m.height) for (x in 0 until m.width)
                if (m[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(link.removePrefix("http://"), style = Type.bodyLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold))
            Text("The booth is asked to let it in the first time", style = Type.body.copy(color = T.text2), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun QrKey(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(T.secondaryContainer)
        .clickable(role = Role.Button, onClickLabel = name, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Icon(icon, null, tint = T.onSecondaryContainer, modifier = Modifier.size(20.dp))
        Text(label, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer))
    }
}
