package com.hydrogen.ai.desktop

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hydrogen.ai.data.AndroidImageCodec
import com.hydrogen.ai.model.ShareIntentParser

internal const val FIX_UNSUPPORTED = "Your PC can’t take a screenshot for Fleet yet. Update Pagoda Desktop, and share a Fleet folder with this phone."

/** A screenshot for one goal: drawn again small, so nothing hidden in the original file comes along. Never logged or saved. */
internal class DeskGoalPicture(val jpeg: ByteArray)

/** "Fix on my PC" in Android's share sheet. It only opens the goal page with the picture, and nothing is sent without a press there. */
internal object DeskFix {
    /** The share entry in the manifest. It stays off until a PC said that it takes screenshots. */
    const val ENTRY = "com.hydrogen.ai.FixOnPc"
    /** The longest side the PC would use. */
    const val EDGE = 1568
    /** Small enough for mobile data. Text in a screenshot stays readable. */
    private const val SIZE_AIM = 600_000L
    private const val READ_LIMIT = 40L * 1024 * 1024

    /** A shared screenshot that no goal page has taken yet. In memory only, so it outlives a turned screen but not Pagoda. */
    var waiting by mutableStateOf<DeskGoalPicture?>(null)

    fun offer(context: Context, on: Boolean) {
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        val entry = ComponentName(context.packageName, ENTRY)
        val packages = context.packageManager
        if (packages.getComponentEnabledSetting(entry) != state) packages.setComponentEnabledSetting(entry, state, PackageManager.DONT_KILL_APP)
    }

    fun isEntry(intent: Intent?) = intent?.component?.className == ENTRY

    /** The one picture in a share to [ENTRY]. Its extras come from another app, so anything odd is no picture. */
    @Suppress("DEPRECATION")
    fun shared(intent: Intent?, ownPackage: String): String? = runCatching {
        if (!isEntry(intent) || intent?.action != Intent.ACTION_SEND) return null
        intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.toString()?.takeIf { ShareIntentParser.isAcceptableStream(it, ownPackage) }
    }.getOrNull()

    /** Null when the picture can't be read or isn't complete. */
    fun read(context: Context, uri: String): DeskGoalPicture? = try {
        (AndroidImageCodec.read(context, uri, "image/*", READ_LIMIT) as? AndroidImageCodec.Read.Bytes)?.data
            ?.takeUnless(AndroidImageCodec::isCutOff)
            ?.let { AndroidImageCodec.decodeUpright(it, EDGE) }
            ?.let { bitmap -> try { AndroidImageCodec.encodeJpeg(bitmap, aim = SIZE_AIM) } finally { bitmap.recycle() } }
            ?.let(::DeskGoalPicture)
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
