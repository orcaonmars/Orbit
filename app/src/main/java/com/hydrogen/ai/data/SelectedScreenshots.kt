package com.hydrogen.ai.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.hydrogen.ai.model.ShareIntentParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// Some document pickers ignore the requested limit. Never query a whole unbounded result.
internal const val SCREENSHOT_LIMIT = 500

internal data class SelectedScreenshot(val uri: Uri, val takenAt: Long, val size: Long?, val mime: String)
internal enum class ScreenshotNotice { PICKER_UNAVAILABLE, TOO_MANY, ALREADY_IN_DRAFT, COULD_NOT_CHECK, NO_RECENT }
internal data class ScreenshotBatch(val shots: List<SelectedScreenshot>, val notice: ScreenshotNotice? = null)

/**
 * The picker supplies individual read grants, not permission to list an album. Only inspect
 * those items. Don't infer capture time from a file's modification time or its import date.
 */
internal suspend fun recentScreenshots(
    app: Context,
    choices: List<Uri>,
    since: Long,
    now: Long
): ScreenshotBatch = withContext(Dispatchers.IO) {
    if (choices.size > SCREENSHOT_LIMIT) {
        return@withContext ScreenshotBatch(emptyList(), ScreenshotNotice.TOO_MANY)
    }
    var unavailable = 0
    val recent = choices.distinct().mapNotNull { uri ->
        ensureActive()
        val shot = screenshotMetadata(app, uri)
        when {
            shot == null || shot.takenAt > now -> { unavailable++; null }
            shot.takenAt <= since -> null
            else -> shot
        }
    }.sortedBy { it.takenAt }
    val notice = when {
        unavailable > 0 -> ScreenshotNotice.COULD_NOT_CHECK
        recent.isEmpty() -> ScreenshotNotice.NO_RECENT
        else -> null
    }
    ScreenshotBatch(recent, notice)
}

private fun screenshotMetadata(app: Context, uri: Uri): SelectedScreenshot? {
    if (uri.scheme != "content" || !ShareIntentParser.isAcceptableStream(uri.toString(), app.packageName)) return null
    val date = MediaStore.Images.ImageColumns.DATE_TAKEN
    val columns = arrayOf(date, OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    return try {
        val resolver = app.contentResolver
        val mime = resolver.getType(uri)?.lowercase() ?: return null
        if (mime !in screenshotTypes) return null
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val captured = cursor.getLong(cursor.getColumnIndexOrThrow(date))
            val name = cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) ?: return null
            val size = cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }
                ?.let(cursor::getLong)
            if (captured <= 0 || size != null && size !in 1..LocalAttachmentStorage.DEFAULT_MAX_PERSIST_BYTES ||
                cursor.moveToNext()) return null
            // The Android picker may replace local names with a numeric ID. In that case
            // the user identifies screenshots in Albums, and reviews the strip before Add.
            val opaque = uri.authority == MediaStore.AUTHORITY && numericName.matches(name)
            if (!opaque && !screenshotName.containsMatchIn(name)) return null
            SelectedScreenshot(uri, captured, size, mime)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null // Revoked, unsupported metadata or unreadable. Don't expose paths or provider errors.
    }
}

private val screenshotTypes = mapOf(
    "image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp",
    "image/heic" to "heic", "image/heif" to "heif", "image/avif" to "avif"
)
private val screenshotName = Regex("^(screen[ _-]?(shot|capture)|截图|截屏|螢幕截圖|屏幕截图)", RegexOption.IGNORE_CASE)
private val numericName = Regex("[0-9]+\\.[a-zA-Z0-9]+")

/** Revalidate the selected item right before copying. The normal importer owns size and cancellation cleanup. */
internal suspend fun LocalAttachmentStorage.importScreenshot(
    app: Context, shot: SelectedScreenshot, number: Int
): AttachmentImportResult {
    if (withContext(Dispatchers.IO) { screenshotMetadata(app, shot.uri) } != shot) {
        return AttachmentImportResult.Failure("That screenshot changed or is no longer available. Choose it again.")
    }
    return importFromStream("Screenshot $number." + screenshotTypes.getValue(shot.mime), shot.mime, shot.size ?: 0L) {
        app.contentResolver.openInputStream(shot.uri)
    }
}
