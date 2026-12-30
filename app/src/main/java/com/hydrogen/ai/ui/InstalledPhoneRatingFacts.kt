package com.hydrogen.ai.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.PhoneModelCandidate
import java.io.File

internal fun phoneRatingSoc(): String? = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else null

/** Uses the execution route's context and the actual verified file. Never infer fit from file size alone. */
internal data class InstalledPhoneFacts(val candidates: List<PhoneModelCandidate>, val blockedDigests: Set<String>)

internal fun installedPhoneCandidates(ctx: Context, files: List<Pair<InstalledModel, File>>): InstalledPhoneFacts {
    val memory = ActivityManager.MemoryInfo()
    ctx.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
    // Read the same digest-keyed load markers that guard OnDeviceBackend, without changing them.
    val markers = ctx.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE).all
    val blocked = mutableSetOf<String>()
    val candidates = files.map { (file, verifiedFile) ->
        val marker = if (markers.containsKey(file.sha256)) markers[file.sha256] as? Int ?: 0 else null
        val readiness = installedPhoneReadiness(file, verifiedFile, memory.totalMem, memory.availMem, memory.lowMemory, marker)
        if (readiness.loadInterrupted) blocked.add(file.sha256)
        PhoneModelCandidate(id = "gguf:${file.sha256}", fit = readiness.fit, sizeBytes = file.size, parameters = file.parameters,
            quant = file.quant, measuredWordsPerSecond = file.measuredWordsPerSecond, activeParameters = file.activeParameters)
    }
    return InstalledPhoneFacts(candidates, blocked)
}
