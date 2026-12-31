package com.hydrogen.ai.model.download

import com.hydrogen.ai.model.offline.GgufHeader
import com.hydrogen.ai.model.offline.HubModelLink
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.LocalFileImport
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.model.offline.PhoneModelFileUse
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.UUID

/** The reviewed files have immutable identities. A retry never consults a moving branch. */
internal data class ModelDownload(val model: ModelFileRef, val licence: String?, val vision: ModelFileRef? = null) {
    init {
        require(HubModelLink.validRepo(model.repo))
        require(licence == null || (licence.isNotBlank() && licence.length <= 128))
        if (vision != null) {
            require(model.repo == vision.repo && model.revision == vision.revision)
            require(model.sha256 != vision.sha256 && model.path != vision.path)
            require(model.size <= Long.MAX_VALUE - DISK_MARGIN - vision.size)
        }
    }
    val bytes get() = model.size + (vision?.size ?: 0)
    val key get() = model.sha256 + (vision?.let { "-${it.sha256}" } ?: "")

    /** All partial data and the approval marker are removed by the same profile cleanup as the model index. */
    fun staging(filesDir: File): File {
        val folder = File(filesDir, ModelStore.FOLDER)
        val incoming = File(folder, "download-$key")
        if (Files.isSymbolicLink(folder.toPath()) || Files.isSymbolicLink(incoming.toPath())) {
            throw InvalidTransfer("Invalid model directory")
        }
        return incoming
    }

    fun approve(filesDir: File, id: String) {
        require(UUID.fromString(id).toString() == id)
        val dir = staging(filesDir)
        Files.createDirectories(dir.toPath())
        Files.createFile(File(dir, id).toPath())
    }

    fun install(
        filesDir: File,
        id: String,
        transfer: VerifiedModelTransfer,
        active: () -> Unit,
        clearLoadMarker: (String) -> Unit
    ) {
        require(UUID.fromString(id).toString() == id)
        val dir = staging(filesDir)
        val ticket = File(dir, id)
        fun approved() {
            active()
            if (!Files.isRegularFile(ticket.toPath(), NOFOLLOW_LINKS)) throw InvalidTransfer("Download cancelled")
        }
        approved()
        val file = transfer.download(model, vision, ::approved)
        val (header, parameters) = try {
            GgufHeader.inspectForImport(file).also {
                if (!LocalFileImport.supported(it.first)) throw IOException("Unsupported model")
            }
        } catch (e: IOException) {
            file.delete()
            throw InvalidTransfer("Invalid model")
        }
        val extra = vision?.let { ref ->
            val projector = transfer.download(ref, ::approved)
            try {
                val info = GgufHeader.read(projector)
                if (info.architecture != "clip" || info.weightFileCount != 1) throw IOException("Invalid projector")
            } catch (e: IOException) {
                projector.delete()
                throw InvalidTransfer("Invalid projector")
            }
            projector
        }
        val record = InstalledModel(model.repo, model.path, model.sha256, model.size, licence ?: "unknown",
            header.quant ?: "unknown", parameters, visionFile = extra?.let { "vision-${it.name}" }, experts = header.experts)
        val use = PhoneModelFileUse.claim(model.sha256) ?: throw IOException("Model in use")
        use.use {
            approved()
            ModelStore(filesDir).installDownload(file, extra, record, ::approved)
            clearLoadMarker(model.sha256)
        }
        ticket.delete()
        dir.delete()
    }
}
