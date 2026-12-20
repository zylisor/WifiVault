package com.wifivault.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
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
import com.wifivault.app.core.ScanMerge
import com.wifivault.app.core.ScanText
import com.wifivault.app.core.Sources
import com.wifivault.app.core.WifiQr
import com.wifivault.app.core.WifiRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException

data class ImageResult(val records: List<WifiRecord>)

/** One picture picked with "Select photo": its raw QR values, or the Wi-Fi records read from its text. */
data class PhotoResult(val qrValues: List<String>, val records: List<WifiRecord>)

/** A picture ready for ML Kit: the bitmap, and the quarter turns its EXIF tag asks for. */
private data class Decoded(val bitmap: android.graphics.Bitmap, val rotation: Int)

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

    /**
     * The quarter turns a photo asks for (EXIF orientation). A screenshot has none and gives 0, so
     * it is read exactly as before; a photo taken in the hand is read the right way up.
     */
    private fun exifRotation(uri: Uri): Int = try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            when (android.media.ExifInterface(stream).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL
            )) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    } catch (e: Throwable) {
        0
    }

    private fun decode(uri: Uri): Decoded {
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
            ?: throw IOException("Cannot read image")
        return Decoded(bitmap, exifRotation(uri))
    }

    /** Raw text of every QR code in a decoded image. */
    private suspend fun qrValues(image: InputImage): List<String> {
        val values = ArrayList<String>()
        for (b in barcodeScanner.process(image).await()) {
            val raw = b.rawValue
            if (raw != null) values.add(raw)
        }
        return values
    }

    /** Wi-Fi QR records in a decoded image (a QR code that is not Wi-Fi is skipped). */
    private suspend fun wifiQrRecords(image: InputImage): List<WifiRecord> {
        val fromQr = ArrayList<WifiRecord>()
        for (b in barcodeScanner.process(image).await()) {
            val raw = b.rawValue ?: continue
            val wifi = WifiQr.parse(raw) ?: continue
            fromQr.add(wifi.toRecord(Sources.IMAGE_QR))
        }
        return fromQr
    }

    /** Text records of a decoded image: OCR, with the second look at a bigger or brighter copy. */
    private suspend fun readOcr(image: InputImage, bitmap: Bitmap, rotation: Int): List<WifiRecord> {
        var records = NoteParser.parse(readText(image), Sources.OCR)
        if (needsAnotherLook(records)) {
            // Dense terminal output on a dark screenshot often reads badly the first time: a line
            // can lose its value, its MAC altogether, or keep only the first letters of a name.
            // Look once more at a bigger, brighter copy and add the two reads together, so a
            // value the first read missed or cut short is still saved whole.
            val retry = retryCopy(bitmap)
            if (retry != null) {
                try {
                    val again = NoteParser.parse(
                        readText(InputImage.fromBitmap(retry, rotation)),
                        Sources.OCR
                    )
                    records = ScanMerge.mergeLists(records, again)
                } finally {
                    retry.recycle()
                }
            }
        }
        return records
    }

    /**
     * True when a second look can still add something: nothing was found, or a block came back
     * with its name or password missing (a block of a list read badly, a scan note with a value
     * missing), or a name is so short that the read almost certainly cut it.
     */
    private fun needsAnotherLook(records: List<WifiRecord>): Boolean =
        records.isEmpty() || records.any {
            ScanMerge.needsAnotherLook(it) || it.ssid.isBlank() || it.pass.isBlank() ||
                it.ssid.trim().length in 1..2
        }

    /**
     * One picture picked with "Select photo": the raw text of every QR code in it; when there is
     * no QR code, the Wi-Fi records read from its text (a Termux / scan screenshot). The picture
     * is decoded once, and the OCR runs only when no QR code was found.
     */
    suspend fun readPhoto(uri: Uri): PhotoResult {
        val decoded = withContext(Dispatchers.IO) { decode(uri) }
        val bitmap = decoded.bitmap
        try {
            val image = InputImage.fromBitmap(bitmap, decoded.rotation)
            val values = qrValues(image)
            if (values.isNotEmpty()) return PhotoResult(values, emptyList())
            return PhotoResult(emptyList(), readOcr(image, bitmap, decoded.rotation))
        } finally {
            bitmap.recycle()
        }
    }

    /** Wi-Fi records found in one image: QR first, then OCR. */
    suspend fun readWifi(uri: Uri): ImageResult {
        val decoded = withContext(Dispatchers.IO) { decode(uri) }
        val bitmap = decoded.bitmap
        try {
            val image = InputImage.fromBitmap(bitmap, decoded.rotation)
            val fromQr = wifiQrRecords(image)
            if (fromQr.isNotEmpty()) return ImageResult(fromQr)
            return ImageResult(readOcr(image, bitmap, decoded.rotation))
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * The records of two reads of the same picture: the second read only ever fills a blank value of
     * the first one, or completes a name it cut short (see [ScanMerge.merge] and
     * [ScanMerge.mergeLists]). Anything else keeps the first read untouched.
     */
    private fun combine(first: List<WifiRecord>, second: List<WifiRecord>): List<WifiRecord> =
        ScanMerge.mergeLists(first, second)

    /**
     * The text of one read, put back in reading order from where every line was found (see
     * [ScanText]). The engine's own order is kept only for a line that came back without a position.
     */
    private suspend fun readText(image: InputImage): String {
        val text = withContext(Dispatchers.Default) { textRecognizer().process(image).await() }
        val fragments = ArrayList<ScanText.Fragment>()
        val unplaced = ArrayList<String>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox
                if (box == null) {
                    unplaced.add(line.text)
                } else {
                    fragments.add(
                        ScanText.Fragment(line.text, box.left, box.top, box.right, box.bottom)
                    )
                }
            }
        }
        val reflowed = ScanText.reflow(fragments)
        if (unplaced.isEmpty()) return reflowed
        return (reflowed + "\n" + unplaced.joinToString("\n")).trim()
    }

    /**
     * A second copy of a picture for a second OCR try: bigger when the picture is small (thin,
     * dense terminal text needs more pixels to separate the letters) and turned into dark text
     * on a light background when the picture is mostly dark, like a terminal window.
     * Returns null when there is nothing better to try.
     */
    private fun retryCopy(source: Bitmap): Bitmap? {
        val longSide = maxOf(source.width, source.height)
        val scale =
            if (longSide in 1 until RETRY_LONG_SIDE) RETRY_LONG_SIDE.toFloat() / longSide else 1f
        val width = (source.width * scale).toInt().coerceIn(1, MAX_OCR_SIDE)
        val height = (source.height * scale).toInt().coerceIn(1, MAX_OCR_SIDE)
        val bigger = if (width != source.width || height != source.height) {
            Bitmap.createScaledBitmap(source, width, height, true)
        } else {
            null
        }
        val base = bigger ?: source
        val flipped = if (isMostlyDark(base)) invert(base) else null
        if (flipped == null) return bigger
        if (bigger != null) bigger.recycle()
        return flipped
    }

    /** True when most of the picture is dark, like a terminal window. */
    private fun isMostlyDark(bitmap: Bitmap): Boolean = try {
        val stepX = maxOf(1, bitmap.width / 40)
        val stepY = maxOf(1, bitmap.height / 40)
        var total = 0L
        var count = 0L
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val c = bitmap.getPixel(x, y)
                val brightness = (((c shr 16) and 0xFF) * 299 +
                    ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
                total += brightness
                count++
                x += stepX
            }
            y += stepY
        }
        count > 0 && total / count < DARK_MEAN
    } catch (e: Exception) {
        false
    }

    /** White text on a black background turned into black text on a white background. */
    private fun invert(source: Bitmap): Bitmap? = try {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        Canvas(out).drawBitmap(source, 0f, 0f, paint)
        out
    } catch (e: Throwable) {
        null
    }

    companion object {
        private const val MAX_SIDE = 3000

        /** The second try looks at a picture of about this many pixels along the long side. */
        private const val RETRY_LONG_SIDE = 3200
        private const val MAX_OCR_SIDE = 3600

        /** Average brightness (0-255) below which a picture counts as a dark terminal. */
        private const val DARK_MEAN = 110
    }
}
