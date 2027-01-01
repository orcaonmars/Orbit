package com.hydrogen.ai.ui

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import com.hydrogen.ai.R
import com.hydrogen.ai.model.download.ModelDownload
import com.hydrogen.ai.model.download.diskMargin
import com.hydrogen.ai.model.offline.FitCheck
import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.GgufHeader
import com.hydrogen.ai.model.offline.HubModelLink
import com.hydrogen.ai.model.offline.LocalFileImport
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.model.offline.PhoneModelCandidate
import com.hydrogen.ai.model.offline.PhoneModelRatings
import com.hydrogen.ai.network.OfflinePrompt
import com.hydrogen.ai.network.PhoneFailure
import com.hydrogen.ai.network.catalog.CatalogFile
import com.hydrogen.ai.network.catalog.CatalogLocalMeasurement
import com.hydrogen.ai.network.catalog.HubServices
import com.hydrogen.ai.network.catalog.comparisons
import com.hydrogen.ai.network.catalog.hubServices
import com.hydrogen.ai.network.fitContext
import java.io.IOException

internal data class BrowserMemory(val total: Long, val available: Long, val low: Boolean) {
    // A rough search ceiling at four bits per weight. Only the file header can establish an actual fit.
    private val budget = minOf(available, total - total / 5)
    val maxBytes = if (low || available !in 1..total) 0L else (budget - FitCheck.WORKING_BYTES).coerceAtLeast(0)
    val maxParameters = maxBytes.coerceAtMost(Long.MAX_VALUE / 2) * 2

    fun check(header: GgufHeader, bytes: Long, extra: Long): FitVerdict? {
        if (low || !LocalFileImport.supported(header)) return FitVerdict.WONT_FIT
        return try {
            val tokens = fitContext(OfflinePrompt.context(total), header.trainingContext)
            val fit = FitCheck.assess(header, bytes, tokens, total, available, extra)
            fit.verdict.takeIf { fit.requiredBytes != null }
        } catch (_: PhoneFailure) { FitVerdict.WONT_FIT }
    }

    companion object {
        fun read(context: Context): BrowserMemory {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
            return BrowserMemory(info.totalMem, info.availMem, info.lowMemory)
        }
    }
}

internal class PhoneHubCatalog(
    private val context: Context,
    private val memory: () -> BrowserMemory = { BrowserMemory.read(context) },
    private val services: HubServices = hubServices,
    private val freeBytes: () -> Long = { StatFs(context.filesDir.absolutePath).availableBytes },
    private val download: (ModelDownload) -> Unit
) : BrowserCatalog {
    val limit = memory().maxParameters

    override fun search(query: String, maxParameters: Long) =
        services.catalog.search(query, maxParameters)
            .map { BrowserModel(it.id, it.downloads) }

    override fun webSearch(query: String, maxParameters: Long) = services.catalog.webSearch(query, maxParameters)

    override fun files(repo: String) = files(HubModelLink(repo))

    override fun files(link: HubModelLink): BrowserFiles {
        if (!HubModelLink.validModelRepo(link.repo)) return BrowserFiles.Unavailable
        val store = ModelStore(context.filesDir)
        val installed = store.availableFiles().associateBy { it.first.sha256 }
        val free = freeBytes()
        var gated = false
        val choices = services.catalog.files(link.repo, Long.MAX_VALUE, link.revision) { gated = true }
            ?: return if (gated) BrowserFiles.Gated else BrowserFiles.Unavailable
        val observations = installed.mapNotNull { (hash, pair) ->
            pair.first.measuredWordsPerSecond?.let { hash to CatalogLocalMeasurement(pair.first.size, it) }
        }.toMap()
        val details = choices.comparisons(observations).associateBy { it.file.path }
        val refs = choices.files.associateBy { it.ref.path }
        val target = link.file?.let { refs[it] ?: return BrowserFiles.Unavailable }
        val now = memory()
        val soc = phoneRatingSoc()

        fun row(file: CatalogFile): BrowserFile {
            val ref = file.ref
            val local = installed[ref.sha256]?.takeIf { it.first.size == ref.size }
            val fitsLimit = (choices.parameters ?: 0L) <= limit && leavesRoom(ref.size, free) && ref.size <= now.maxBytes
            val verdict = when {
                !fitsLimit -> FitVerdict.WONT_FIT
                local != null -> installedPhoneFit(local.first, local.second, now.total, now.available, now.low)
                else -> null
            }
            val rating = details[ref.path]?.let {
                val candidate = PhoneModelCandidate(ref.sha256, verdict, ref.size, local?.first?.parameters ?: it.parameters,
                    local?.first?.quant ?: it.quant, it.measuredWordsPerSecond, local?.first?.activeParameters)
                PhoneModelRatings.rate(candidate, soc).takeIf { result -> result.speed != null || result.quality != null }
            }
            val status = when {
                local != null -> R.string.hub_browser_installed
                !leavesRoom(ref.size, free) -> R.string.hub_browser_storage
                file.projector -> R.string.hub_browser_optional
                else -> fitCopy(verdict)
            }
            return BrowserFile(ref.path, file.quant ?: ref.path.substringAfterLast('/'), ref.size,
                context.getString(status), "", fitsLimit && verdict != FitVerdict.WONT_FIT, rating)
        }

        val variants = choices.files.filter { !it.projector && (target == null || target.projector || it == target) }
        // A projector and a decoder cannot be the same bytes, even under different file names.
        val weightIds = variants.mapTo(mutableSetOf()) { it.ref.sha256 }
        val extras = choices.files.filter {
            it.projector && it.ref.sha256 !in weightIds && (target?.projector != true || it == target)
        }
        if (target?.projector == true && target !in extras) return BrowserFiles.Unavailable
        fun selection(file: BrowserFile, extra: BrowserFile?): ModelDownload {
            val main = variants.single { it.ref.path == file.filename }.ref
            val projector = extra?.let { chosen -> extras.single { it.ref.path == chosen.filename }.ref }
            return ModelDownload(main, choices.licence, projector)
        }
        return BrowserFiles.Available(choices.revision, choices.licence, choices.licenceUrl,
            variants.map(::row), extras.map(::row), checkFit = { file, extra ->
                val plan = selection(file, extra)
                checkFit(plan, store)
            }) { file, extra -> download(selection(file, extra)) }
    }

    /** The same rule as the download itself. */
    private fun leavesRoom(size: Long, free: Long) = size + diskMargin(size) <= free

    private fun checkFit(plan: ModelDownload, store: ModelStore): FitVerdict? {
        if (!leavesRoom(plan.bytes, freeBytes()) || plan.bytes > memory().maxBytes) return FitVerdict.WONT_FIT
        val ref = plan.model
        return try {
            val header = store.resolve(ref.sha256)?.takeIf { it.length() == ref.size }?.let(GgufHeader::read)
                ?: services.preview.read(ref, context.cacheDir, GgufHeader::read) ?: return null
            memory().check(header, ref.size, plan.vision?.size ?: 0)
        } catch (_: IOException) { null }
          catch (_: IllegalArgumentException) { null }
    }
}
