package com.wifivault.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.Sources
import com.wifivault.app.core.WifiQr
import com.wifivault.app.core.WifiRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException

data class ImageResult(val records: List<WifiRecord>)

/**
 * Reads one image at a time: first looks for a Wi-Fi QR code, otherwise runs OCR on the text.
 * Each bitmap is freed right after use so memory stays flat even for hundreds of images.
 */
class ImageReader(private val context: Context) {

    private val barcodeScanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
    )
    private var recognizer: TextRecognizer? = null

    private fun textRecognizer(): TextRecognizer {
        val existing = recognizer
        if (existing != null) return existing
        val created = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer = created
        return created
    }

    fun close() {
        barcodeScanner.close()
        recognizer?.close()
    }

    private fun decode(uri: Uri): Bitmap {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        val first = resolver.openInputStream(uri) ?: throw IOException("Cannot open image")
        first.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not an image")

        var sample = 1
        while (bounds.outWidth / sample > MAX_SIDE || bounds.outHeight / sample > MAX_SIDE) {
            sample *= 2
        }
        val options = BitmapFactory.Options()
        options.inSampleSize = sample
        val second = resolver.openInputStream(uri) ?: throw IOException("Cannot open image")
        val bitmap = second.use { BitmapFactory.decodeStream(it, null, options) }
        return bitmap ?: throw IOException("Cannot read image")
    }

    /** Raw text of every QR code found in the image (used by the gallery button). */
    suspend fun readQrValues(uri: Uri): List<String> {
        val bitmap = withContext(Dispatchers.IO) { decode(uri) }
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val values = ArrayList<String>()
            for (b in barcodeScanner.process(image).await()) {
                val raw = b.rawValue
                if (raw != null) values.add(raw)
            }
            return values
        } finally {
            bitmap.recycle()
        }
    }

    /** Wi-Fi records found in one image: QR first, then OCR. */
    suspend fun readWifi(uri: Uri): ImageResult {
        val bitmap = withContext(Dispatchers.IO) { decode(uri) }
        try {
            val image = InputImage.fromBitmap(bitmap, 0)

            val fromQr = ArrayList<WifiRecord>()
            for (b in barcodeScanner.process(image).await()) {
                val raw = b.rawValue ?: continue
                val wifi = WifiQr.parse(raw) ?: continue
                fromQr.add(wifi.toRecord(Sources.IMAGE_QR))
            }
            if (fromQr.isNotEmpty()) return ImageResult(fromQr)

            val text = textRecognizer().process(image).await().text
            return ImageResult(NoteParser.parse(text, Sources.OCR))
        } finally {
            bitmap.recycle()
        }
    }

    companion object {
        private const val MAX_SIDE = 3000
    }
}
