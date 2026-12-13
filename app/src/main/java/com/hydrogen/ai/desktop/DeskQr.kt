package com.hydrogen.ai.desktop

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun readDeskQr(bitmap: Bitmap): String {
    val w = bitmap.width
    val h = bitmap.height
    require(w in 1..2048 && h in 1..2048)
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    return decodeDeskQr(w, h, pixels)
}

internal fun decodeDeskQr(width: Int, height: Int, pixels: IntArray): String {
    val source = RGBLuminanceSource(width, height, pixels)
    val reader = QRCodeReader()
    val photo = mapOf(DecodeHintType.TRY_HARDER to true)
    val hybrid = BinaryBitmap(HybridBinarizer(source))
    try {
        return reader.decode(hybrid, photo).text
    } catch (_: ReaderException) {
        // Dense, aligned codes can confuse finder detection. Pure mode samples the grid
        // directly and assumes upright modules, so retry each rotation on the same pixels.
        val pure = mapOf(DecodeHintType.PURE_BARCODE to true)
        val luminance = source.matrix
        val rotated = ByteArray(luminance.size)
        for (turn in 0..3) {
            val image = if (turn == 0) hybrid else {
                for (y in 0 until height) for (x in 0 until width) {
                    val at = when (turn) {
                        1 -> x * height + height - 1 - y
                        2 -> luminance.lastIndex - (y * width + x)
                        else -> (width - 1 - x) * height + y
                    }
                    rotated[at] = luminance[y * width + x]
                }
                val w = if (turn == 2) width else height
                val h = if (turn == 2) height else width
                val gray = PlanarYUVLuminanceSource(rotated, w, h, 0, 0, w, h, false)
                BinaryBitmap(HybridBinarizer(gray))
            }
            try { return reader.decode(image, pure).text } catch (_: ReaderException) { }
        }
        return reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), photo).text
    }
}

private fun readPhoto(file: File): String {
    require(file.length() in 1..32L * 1024 * 1024)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    require(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768)
    var scale = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) > 1600 * scale) scale *= 2
    val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = scale }))
    return try { readDeskQr(bitmap) } finally { bitmap.recycle() }
}

/** Same user-initiated FileProvider camera contract as the chat composer, without importing an attachment. */
@Composable
internal fun rememberDeskPicker(onCode: (String) -> Unit, onError: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    require(uri.scheme == "content" && uri.authority != "${context.packageName}.fileprovider")
                    val file = File.createTempFile("orbit-qr-", ".tmp", context.cacheDir)
                    try {
                        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            file.outputStream().use { output ->
                                val bytes = ByteArray(8192)
                                var total = 0
                                while (true) {
                                    val count = input.read(bytes)
                                    if (count < 0) break
                                    total += count
                                    require(count > 0 && total <= 16 * 1024 * 1024)
                                    output.write(bytes, 0, count)
                                }
                            }
                        }
                        readPhoto(file)
                    } finally { file.delete() }
                }
                onCode(text)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                onError("Choose an image of just the QR code, up to 16 MB.")
            }
        }
    }
    return {
        try { picker.launch("image/*") } catch (_: Exception) { onError("Paste the code from your PC instead.") }
    }
}

@Composable
internal fun rememberDeskCamera(onCode: (String) -> Unit, onError: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val directory = File(context.cacheDir, "camera")
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val name = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (!name.matches(Regex("desk-[0-9]+\\.jpg"))) return@rememberLauncherForActivityResult
        val file = File(directory, name)
        scope.launch {
            try {
                if (saved) onCode(withContext(Dispatchers.IO) { readPhoto(file) })
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                onError("Could not read the QR code. Fill the photo with the whole square or paste the code.")
            } finally {
                file.delete()
            }
        }
    }
    return {
        try {
            directory.mkdirs()
            directory.listFiles()?.filter { it.name.matches(Regex("desk-[0-9]+\\.jpg")) }?.forEach { it.delete() }
            val file = File.createTempFile("desk-", ".jpg", directory)
            pending = file.name
            launcher.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
        } catch (_: Exception) {
            pending?.let { File(directory, it).delete() }
            pending = null
            onError("Camera unavailable. Copy the code as text from your PC.")
        }
    }
}
