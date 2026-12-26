package com.abyss.plugin.phoneserver.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** 访问地址二维码（ZXing 纯 Java 生成，Canvas 逐格绘制；无网络、无原生库）。 */
@Composable
internal fun QrCode(text: String, modifier: Modifier = Modifier, size: Dp = 240.dp) {
    val matrix = remember(text) {
        runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 0)
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        }.getOrNull()
    }
    Canvas(
        modifier = modifier
            .size(size)
            .background(Color.White)
            .padding(8.dp),
    ) {
        val qr = matrix ?: return@Canvas
        val count = qr.width.coerceAtLeast(1)
        val cell = Size(this.size.width / count, this.size.height / count)
        for (x in 0 until count) {
            for (y in 0 until count) {
                if (qr.get(x, y)) {
                    drawRect(color = Color.Black, topLeft = Offset(x * cell.width, y * cell.height), size = cell)
                }
            }
        }
    }
}
