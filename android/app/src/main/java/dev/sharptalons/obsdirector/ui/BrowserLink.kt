package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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

/** Under the OBS PC in Settings: the link anyone on the booth's network opens to connect in a browser. */
@Composable
fun BrowserLinkCard(ip: String) {
    val link = webLink(ip)
    val clipboard = LocalClipboardManager.current
    var copied by remember(link) { mutableStateOf(false) }
    var showQr by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(T.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "Connect in a browser: $link" }) {
            Text("Connect in a browser", style = Type.body.copy(fontWeight = FontWeight.SemiBold))
            Text(link, style = Type.body.copy(color = T.accent, fontWeight = FontWeight.SemiBold))
            Text("Open it on any phone or computer on this network, or show the QR code to scan.", style = Type.small)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton(if (copied) "Copied" else "Copy", Icons.Outlined.ContentCopy, Modifier.weight(1f), height = 40.dp) {
                clipboard.setText(AnnotatedString(link)); copied = true
            }
            PrimaryButton("QR code", Icons.Outlined.QrCode2, Modifier.weight(1f), height = 40.dp) { showQr = true }
        }
    }
    if (showQr) QrDialog(link) { showQr = false }
}

@Composable
fun QrDialog(link: String, onDone: () -> Unit) {
    val m = remember(link) { qrMatrix(link) }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = T.raised,
        title = { Text("Scan to connect", style = Type.cardTitle) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Point another phone's camera at the code, then tap the link it shows. OBS Director opens in its browser and asks the booth to let it in.",
                    style = Type.small)
                Canvas(Modifier.size(260.dp).clip(RoundedCornerShape(16.dp)).background(Color.White)
                    .semantics { contentDescription = "QR code for $link" }) {
                    val cell = size.width / m.width
                    for (y in 0 until m.height) for (x in 0 until m.width)
                        if (m[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                }
                Text(link, style = Type.body.copy(color = T.accent, fontWeight = FontWeight.SemiBold))
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done", color = T.accent) } },
    )
}
