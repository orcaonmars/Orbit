package com.hydrogen.ai.data

import android.content.Context
import android.util.Base64
import com.hydrogen.ai.model.HydrogenDefaults
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

data class EncodedImagePayload(
    val mimeType: String,
    val base64Data: String,
    val sizeBytes: Long
)

sealed interface ImageLoadResult {
    data class Success(val payload: EncodedImagePayload) : ImageLoadResult
    data class MissingOrUnreadable(val reason: String) : ImageLoadResult
}

interface ImagePayloadLoader {
    suspend fun loadImage(localUri: String, expectedMimeType: String): ImageLoadResult
}

internal fun readAndEncodeImageStream(
    input: InputStream,
    resolvedMime: String,
    maxBytes: Long,
    encodeBase64: (ByteArray) -> String
): ImageLoadResult {
    val buffer = ByteArray(8192)
    val out = ByteArrayOutputStream()
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) return ImageLoadResult.MissingOrUnreadable("Attachment stream returned no data.")
        total += read
        if (total > maxBytes) {
            return ImageLoadResult.MissingOrUnreadable(
                "Image exceeds max allowed size (${maxBytes / (1024 * 1024)} MB)."
            )
        }
        out.write(buffer, 0, read)
    }
    val bytes = out.toByteArray()
    if (bytes.isEmpty()) {
        return ImageLoadResult.MissingOrUnreadable("Attachment file is empty.")
    }
    return ImageLoadResult.Success(
        EncodedImagePayload(
            mimeType = resolvedMime,
            base64Data = encodeBase64(bytes),
            sizeBytes = bytes.size.toLong()
        )
    )
}

internal fun prepareImagePayload(
    rawData: ByteArray,
    rawMimeType: String,
    width: Int,
    height: Int,
    needsReencode: () -> Boolean,
    reencodeToJpeg: () -> ByteArray?,
    encodeBase64: (ByteArray) -> String
): ImageLoadResult {
    if (width <= 0 || height <= 0) {
        return ImageLoadResult.MissingOrUnreadable("Attachment image is corrupt or unreadable.")
    }
    // A photo that goes as it is keeps its pixels but not its metadata. One Pagoda can't clean is re-encoded instead.
    val asIs = if (needsReencode()) null else ImageMetadata.strip(rawData)
    val (data, mime) = if (asIs == null) {
        val shrunk = reencodeToJpeg()
        if (shrunk == null || shrunk.isEmpty()) {
            return ImageLoadResult.MissingOrUnreadable("Failed to re-encode attachment image.")
        }
        shrunk to "image/jpeg"
    } else {
        asIs to rawMimeType
    }
    return ImageLoadResult.Success(
        EncodedImagePayload(
            mimeType = mime,
            base64Data = encodeBase64(data),
            sizeBytes = data.size.toLong()
        )
    )
}

/**
 * Loads a photo for sending. Large or sideways photos are shrunk to [ImageSendSizing.MAX_EDGE_PX] on their longest
 * side and sent as JPEG; small compatible files keep their exact pixels and lose only their metadata. The saved original is only read.
 */
class AndroidContentImagePayloadLoader(
    private val context: Context,
    private val maxBytes: Long = HydrogenDefaults.DEFAULT_MAX_IMAGE_BYTES
) : ImagePayloadLoader {

    override suspend fun loadImage(localUri: String, expectedMimeType: String): ImageLoadResult =
        withContext(Dispatchers.IO) {
            try {
                val read = AndroidImageCodec.read(context, localUri, expectedMimeType, maxBytes)
                val bytes = when (read) {
                    is AndroidImageCodec.Read.Failed -> return@withContext ImageLoadResult.MissingOrUnreadable(read.reason)
                    is AndroidImageCodec.Read.Bytes -> read
                }
                val bounds = AndroidImageCodec.bounds(bytes.data)
                prepareImagePayload(
                    rawData = bytes.data,
                    rawMimeType = bytes.mimeType,
                    width = bounds.width,
                    height = bounds.height,
                    needsReencode = {
                        ImageSendSizing.needsReencode(
                            bytes.data.size.toLong(), bounds.width, bounds.height, bytes.mimeType, bounds.rotatedOrFlipped
                        )
                    },
                    reencodeToJpeg = {
                        AndroidImageCodec.decodeUpright(bytes.data, ImageSendSizing.MAX_EDGE_PX)?.let { bitmap ->
                            try {
                                AndroidImageCodec.encodeJpeg(bitmap)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    },
                    encodeBase64 = { Base64.encodeToString(it, Base64.NO_WRAP) }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                ImageLoadResult.MissingOrUnreadable("Not enough memory to prepare this photo.")
            } catch (_: Exception) {
                ImageLoadResult.MissingOrUnreadable("Failed to read attachment.")
            }
        }
}
