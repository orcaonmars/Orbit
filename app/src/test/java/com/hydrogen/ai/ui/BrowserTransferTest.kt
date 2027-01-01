package com.hydrogen.ai.ui

import com.hydrogen.ai.model.download.ModelDownload
import com.hydrogen.ai.model.download.ModelFileRef
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class BrowserTransferTest {
    private val model = ModelFileRef("owner/test", "d".repeat(40), "main/model.gguf", 123L, "a".repeat(64))
    private val vision = model.copy(path = "mmproj.gguf", size = 42L, sha256 = "b".repeat(64))
    private val plan = ModelDownload(model, "mit", vision)
    private val transfer = BrowserTransfer(plan, UUID.randomUUID())

    @Test fun recreationKeepsTheExactReviewedFilesAndWork() {
        for (original in listOf(transfer, transfer.copy(plan = ModelDownload(model, null)))) {
            assertEquals(original, BrowserTransfer.restore("main", original.save("main")))
        }
    }

    @Test fun restorationNeverStartsANewDownloadOrCrossesProfiles() {
        assertNull(BrowserTransfer.restore("main", BrowserTransfer(plan).save("main")))
        val saved = transfer.save("main")
        assertNull(BrowserTransfer.restore("second", saved))
        assertNull(BrowserTransfer.restore("main", saved.dropLast(1)))
        for ((index, invalid) in listOf(1 to "", 3 to "main", 4 to "../path.gguf", 5 to "no", 10 to model.sha256)) {
            assertNull(BrowserTransfer.restore("main", saved.toMutableList().apply { this[index] = invalid }))
        }
    }
}
