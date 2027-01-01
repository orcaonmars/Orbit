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

internal data class InstalledPhoneReadiness(val fit: FitVerdict?, val loadInterrupted: Boolean = false)

internal fun installedPhoneFit(model: InstalledModel, file: File?, total: Long, available: Long, lowMemory: Boolean): FitVerdict? =
    installedPhoneReadiness(model, file, total, available, lowMemory, null).fit

internal fun installedPhoneReadiness(model: InstalledModel, file: File?, total: Long, available: Long,
    lowMemory: Boolean, blockedAtContext: Int?): InstalledPhoneReadiness {
    if (lowMemory) return InstalledPhoneReadiness(FitVerdict.WONT_FIT)
    // The index stores an optional projector name but not its verified size. Don't recommend an uncosted pair.
    if (file == null || total <= 0 || model.visionFile != null) return InstalledPhoneReadiness(null)
    return try {
        val header = GgufHeader.read(file)
        val tokens = fitContext(OfflinePrompt.context(total), header.trainingContext)
        // The execution route refuses a retry at this context or larger after an interrupted load.
        // Do not describe that restriction as a memory verdict; smaller contexts may still load safely.
        if (blockedAtContext != null && tokens >= blockedAtContext) return InstalledPhoneReadiness(null, true)
        val fit = FitCheck.assess(header, model.size, tokens, total, available)
        InstalledPhoneReadiness(fit.verdict.takeIf { fit.requiredBytes != null })
    } catch (_: IOException) { InstalledPhoneReadiness(null) }
      catch (_: PhoneFailure) { InstalledPhoneReadiness(null) }
}
