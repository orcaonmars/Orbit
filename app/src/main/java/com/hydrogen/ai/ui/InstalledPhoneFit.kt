package com.hydrogen.ai.ui

import com.hydrogen.ai.model.offline.FitCheck
import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.GgufHeader
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.network.OfflinePrompt
import com.hydrogen.ai.network.PhoneFailure
import com.hydrogen.ai.network.fitContext
import java.io.File
import java.io.IOException

internal fun installedPhoneFit(model: InstalledModel, file: File?, total: Long, available: Long, lowMemory: Boolean): FitVerdict? {
    if (lowMemory) return FitVerdict.WONT_FIT
    // The index stores an optional projector name but not its verified size. Don't recommend an uncosted pair.
    if (file == null || total <= 0 || model.visionFile != null) return null
    return try {
        val header = GgufHeader.read(file)
        val tokens = fitContext(OfflinePrompt.context(total), header.trainingContext)
        val fit = FitCheck.assess(header, model.size, tokens, total, available)
        fit.verdict.takeIf { fit.requiredBytes != null }
    } catch (_: IOException) { null }
      catch (_: PhoneFailure) { null }
}
