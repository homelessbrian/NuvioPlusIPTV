package com.nuvio.tv.core.qr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter

object QrCodeGenerator {

    fun generate(content: String, size: Int = 512, margin: Int = 4): Bitmap {
        val writer = QRCodeWriter()
        val bitMatrix = writer.encode(
            content,
            BarcodeFormat.QR_CODE,
            size,
            size,
            mapOf(
                EncodeHintType.MARGIN to margin.coerceAtLeast(3),
                EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
        )

        val w = bitMatrix.width
        val h = bitMatrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    internal data class ModuleGrid(val left: Int, val top: Int, val moduleSize: Int, val modules: Int)

    /**
     * Locates the scaled module grid inside [matrix]. The top-left finder pattern starts the
     * symbol and is 7 modules wide, which gives the module size without assuming any padding.
     */
    internal fun moduleGrid(matrix: BitMatrix): ModuleGrid {
        // [left, top, width, height]; the finder patterns pin all four edges of the symbol
        val bounds = matrix.enclosingRectangle ?: return ModuleGrid(0, 0, 1, 0)
        val left = bounds[0]
        val top = bounds[1]
        var x = left
        while (x < matrix.width && matrix[x, top]) x++
        val moduleSize = ((x - left) / 7).coerceAtLeast(1)
        return ModuleGrid(left, top, moduleSize, bounds[2] / moduleSize)
    }
}
