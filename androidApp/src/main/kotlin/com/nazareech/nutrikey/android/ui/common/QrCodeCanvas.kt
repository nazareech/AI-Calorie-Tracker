package com.nazareech.nutrikey.android.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Pure-Compose QR code matrix renderer backed by ZXing [QRCodeWriter].
 * Always renders high-contrast dark modules on a white quiet-zone background so another device's
 * camera scans reliably regardless of Light/Dark theme.
 */
@Composable
fun QrCodeCanvas(
    content: String,
    modifier: Modifier = Modifier,
) {
    val bitMatrix: BitMatrix? = remember(content) {
        if (content.isBlank()) {
            null
        } else {
            runCatching {
                val hints = mapOf(
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                    EncodeHintType.MARGIN to 1,
                    EncodeHintType.CHARACTER_SET to "UTF-8",
                )
                QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .padding(12.dp),
    ) {
        if (bitMatrix != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val matrixWidth = bitMatrix.width
                val matrixHeight = bitMatrix.height
                if (matrixWidth <= 0 || matrixHeight <= 0) return@Canvas
                val cellWidth = size.width / matrixWidth.toFloat()
                val cellHeight = size.height / matrixHeight.toFloat()
                for (y in 0 until matrixHeight) {
                    for (x in 0 until matrixWidth) {
                        if (bitMatrix[x, y]) {
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(x * cellWidth, y * cellHeight),
                                size = Size(cellWidth + 0.5f, cellHeight + 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}
