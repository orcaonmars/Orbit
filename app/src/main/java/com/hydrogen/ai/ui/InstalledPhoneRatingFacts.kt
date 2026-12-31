package com.hydrogen.ai.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.PhoneModelCandidate
import java.io.File

internal fun phoneRatingSoc(): String? = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else null

/** Uses the execution route's context and the actual verified file. Never infer fit from file size alone. */
internal fun installedPhoneCandidates(ctx: Context, files: List<Pair<InstalledModel, File>>): List<PhoneModelCandidate> {
    val memory = ActivityManager.MemoryInfo()
    ctx.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
    return files.map { (file, verifiedFile) ->
        val fit = installedPhoneFit(file, verifiedFile, memory.totalMem, memory.availMem, memory.lowMemory)
        PhoneModelCandidate(id = "gguf:${file.sha256}", fit = fit, sizeBytes = file.size, parameters = file.parameters,
            quant = file.quant, measuredWordsPerSecond = file.measuredWordsPerSecond, activeParameters = file.activeParameters)
    }
}
