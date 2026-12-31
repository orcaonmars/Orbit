package com.hydrogen.ai.ui

import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.ModelStore
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstalledPhoneSettingsSourceTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun readsOnlyCompleteFilesFromTheCurrentProfileAndRefreshesAfterRemoval() {
        val profile = tmp.newFolder("profile-a")
        val other = tmp.newFolder("profile-b")
        val digest = "ab".repeat(32)
        val row = InstalledModel("demo/tiny", "tiny.gguf", digest, 3, "MIT", "Q4", 100)
        val store = ModelStore(profile)
        store.put(row)
        assertTrue(readInstalledPhoneSettings(profile).isEmpty())
        val file = File(File(profile, ModelStore.FOLDER), "$digest.gguf")
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(listOf(ReadyPhoneFile("gguf:$digest", "tiny.gguf", 3)), readInstalledPhoneSettings(profile))
        assertTrue(readInstalledPhoneSettings(other).isEmpty())
        assertTrue(file.delete())
        assertTrue(readInstalledPhoneSettings(profile).isEmpty())
    }
}
