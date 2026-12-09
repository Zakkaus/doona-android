package dev.doona.android.feature.qr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.doona.android.R
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvConfirmContent
import dev.doona.android.designsystem.rv.RvHue
import dev.doona.android.designsystem.rv.RvSheet
import dev.doona.android.designsystem.rv.RvSheetHead

/** A QR code's modules, [size] a side, row by row: true where a module is dark. No quiet zone; the drawing adds it. */
@Immutable
internal class QrModules(val size: Int, private val dark: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = dark[y * size + x]
}

/** [text] as a QR code at error correction M, or null when it does not fit one (a link longer than a QR code holds). */
internal fun qrModules(text: String): QrModules? {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = try {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    } catch (_: WriterException) {
        return null
    } catch (_: IllegalArgumentException) {
        return null
    }
    val size = matrix.width
    return QrModules(size, BooleanArray(size * size) { matrix.get(it % size, it / size) })
}

/**
 * [modules] drawn square across the width: dark modules on white with the four-module quiet zone a reader needs, in
 * either theme (a reader cannot take light on dark). [label] is what a screen reader says for it.
 */
@Composable
internal fun RvQrCode(modules: QrModules, label: String, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(Rv.cardRadius)).background(RvHue.qrPaper).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val cells = modules.size + QUIET_ZONE * 2
            val cell = size.width / cells
            // A hair over a module, so neighbours meet with no seam between them.
            val module = Size(cell + 0.5f, cell + 0.5f)
            for (y in 0 until modules.size) {
                for (x in 0 until modules.size) {
                    if (modules[x, y]) drawRect(RvHue.qrInk, Offset((x + QUIET_ZONE) * cell, (y + QUIET_ZONE) * cell), module)
                }
            }
        }
    }
}

/** A node's share link on its way to 顯示 QR 碼's sheet, with the node's [name]; held only while the sheet is open. */
@Immutable
internal data class RvShownLink(val name: String, val link: String)

/**
 * 顯示 QR 碼's sheet while [shown] is set: the node's name over its share link as a QR code, which another device scans to
 * add the node, then 複製分享連結 ([onCopy]) and 完成. A link too long for a QR code says so instead of a code.
 */
@Composable
internal fun RvQrSheet(shown: RvShownLink?, onCopy: (String) -> Unit, onDismiss: () -> Unit) {
    // The last link stays drawn while the sheet falls away after a close.
    val last = remember { mutableStateOf(RvShownLink("", "")) }
    if (shown != null) last.value = shown
    // The head names the node; the pane is read as what the sheet does.
    RvSheet(shown != null, onDismiss, rvQrHead(last.value), label = stringResource(R.string.rv_menu_show_qr), hideFromRecents = true) {
        RvQrContent(last.value, onCopy, onDismiss)
    }
}

/** [RvQrSheet]'s head: the node's name, which may break anywhere. */
internal fun rvQrHead(shown: RvShownLink) = RvSheetHead(shown.name, keepWords = false)

/** What [RvQrSheet] shows under its head. */
@Composable
internal fun ColumnScope.RvQrContent(shown: RvShownLink, onCopy: (String) -> Unit, onDismiss: () -> Unit) {
    val link = shown.link
    val modules = remember(link) { qrModules(link) }
    RvConfirmContent(
        body = stringResource(if (modules == null) R.string.rv_qr_too_long else R.string.rv_qr_show_body),
        confirm = stringResource(R.string.rv_menu_copy_link),
        dismiss = stringResource(R.string.rv_done),
        onConfirm = {
            onCopy(link)
            onDismiss()
        },
        onDismiss = onDismiss,
    ) {
        modules?.let { RvQrCode(it, stringResource(R.string.rv_menu_show_qr)) }
    }
}

/** The quiet zone around a QR code, in modules, as ISO/IEC 18004 asks. */
private const val QUIET_ZONE = 4
