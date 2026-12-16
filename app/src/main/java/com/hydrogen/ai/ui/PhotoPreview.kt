package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.exifinterface.media.ExifInterface
import com.hydrogen.ai.data.AndroidImageCodec
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.resolveLocalAttachmentFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The tray, message list and inspector share the same limit, even during a fast fling.
private val previewDispatcher = Dispatchers.IO.limitedParallelism(2)
internal const val PHOTO_PREVIEW_EDGE = 1280

/** A null result is loading. A result without pixels is unavailable. */
internal data class AttachmentPreview(val bitmap: ImageBitmap?)

@Composable
internal fun rememberPhotoPreview(localUri: String, maxEdge: Int): AttachmentPreview? {
    val context = LocalContext.current
    // Reset synchronously. An old bitmap must never appear under a new photo number.
    var result by remember(localUri, maxEdge) { mutableStateOf<AttachmentPreview?>(null) }
    LaunchedEffect(localUri, maxEdge) {
        val bitmap = withContext(previewDispatcher) {
            val root = File(context.filesDir, "hydrogen_attachments")
            decodePhotoPreview(root, localUri, maxEdge)
        }
        result = AttachmentPreview(bitmap?.asImageBitmap())
    }
    return result
}

/** Only reads a private copy. Never follows an external URI or loads a whole file into a byte array. */
internal fun decodePhotoPreview(root: File, localUri: String, maxEdge: Int): Bitmap? {
    if (maxEdge !in 1..PHOTO_PREVIEW_EDGE) return null
    return try {
        val file = resolveLocalAttachmentFile(localUri)?.canonicalFile ?: return null
        if (file.parentFile != root.canonicalFile ||
            file.length() !in 1..LocalAttachmentStorage.DEFAULT_MAX_PERSIST_BYTES
        ) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        file.inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        // Sample before allocating pixels. A pixel-count ceiling alone misses long, thin receipts.
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = 1
            while ((longest - 1) / inSampleSize >= maxEdge) {
                if (inSampleSize > Int.MAX_VALUE / 2) return null
                inSampleSize *= 2
            }
        }
        val orientation = try {
            file.inputStream().use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } catch (_: java.io.IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val bitmap = file.inputStream().use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        if (maxOf(bitmap.width, bitmap.height) > maxEdge) {
            bitmap.recycle()
            return null
        }
        val matrix = AndroidImageCodec.orientationMatrix(orientation)
        if (matrix.isIdentity) return bitmap
        try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } finally {
            bitmap.recycle()
        }
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: Exception) {
        null
    }
}
