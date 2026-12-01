package com.hydrogen.ai.data

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Policy regression: platform backup/transfer must not copy private app data off this device. */
class BackupPrivacyRulesTest {
    private val domains = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref"
    )

    private fun read(path: String): Element = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(File("src/main/$path")).documentElement

    private fun assertNoPrivateData(section: Element) {
        assertEquals("Backup policy must not opt any data in", 0, section.getElementsByTagName("include").length)
        val exclusions = section.getElementsByTagName("exclude")
        val excludedRoots = (0 until exclusions.length).map { exclusions.item(it) as Element }
            .filter { it.getAttribute("path") == "." }.map { it.getAttribute("domain") }.toSet()
        assertTrue("Unprotected Android backup domains: ${domains - excludedRoots}", excludedRoots.containsAll(domains))
    }

    @Test fun automaticBackupRemainsDisabledAndReferencesExplicitRules() {
        val app = read("AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        val android = "http://schemas.android.com/apk/res/android"
        assertEquals("false", app.getAttributeNS(android, "allowBackup"))
        assertEquals("@xml/backup_rules", app.getAttributeNS(android, "fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.getAttributeNS(android, "dataExtractionRules"))
    }

    @Test fun legacyBackupExcludesEveryStorageDomain() = assertNoPrivateData(read("res/xml/backup_rules.xml"))

    @Test fun cloudAndDeviceTransferEachExcludeEveryStorageDomain() {
        val rules = read("res/xml/data_extraction_rules.xml")
        for (tag in listOf("cloud-backup", "device-transfer")) {
            val sections = rules.getElementsByTagName(tag)
            assertEquals("Missing or duplicate $tag policy", 1, sections.length)
            assertNoPrivateData(sections.item(0) as Element)
        }
    }
}
