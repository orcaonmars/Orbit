package com.hydrogen.ai.ui

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hydrogen.ai.data.InstallOrigin
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** About Pagoda says which store this copy came from and whether Pagoda's release key signed it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-xhdpi")
class InstallOriginTest {
    @get:Rule val compose = createNamedComposeRule()

    private val app: Context get() = RuntimeEnvironment.getApplication()

    private fun signedWith(vararg certificates: ByteArray, installer: String? = null): InstallOrigin {
        val apps = shadowOf(app.packageManager)
        val info: PackageInfo = apps.getInternalMutablePackageInfo(app.packageName)
        val signers = certificates.map(::Signature).toTypedArray()
        info.signingInfo = SigningInfo().also { shadowOf(it).setSignatures(signers) }
        @Suppress("DEPRECATION") run { info.signatures = signers }
        apps.setInstallSourceInfo(app.packageName, installer, installer)
        return InstallOrigin.read(app)
    }

    @Test fun theReleaseCertificateIsTheOneInTheSecurityPage() {
        val page = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "SECURITY.md") }.first { it.isFile }.readText()
        assertEquals(listOf(InstallOrigin.RELEASE_CERTIFICATE), Regex("`([0-9a-f]{64})`").findAll(page).map { it.groupValues[1] }.toList())
    }

    @Test fun theCertificateIsReadFromTheInstalledCopy() {
        val certificate = byteArrayOf(1, 2, 3)
        val expected = MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }
        val origin = signedWith(certificate)
        assertEquals(expected, origin.certificate)
        assertFalse(origin.signedByOrbit)
        // Two signers are not Pagoda's single one, whichever they are.
        assertNull(signedWith(certificate, byteArrayOf(4)).certificate)
        assertTrue(InstallOrigin(null, InstallOrigin.RELEASE_CERTIFICATE).signedByOrbit)
    }

    @Test fun storesAreNamedAndOtherAppsShowTheirPackage() {
        fun store(installer: String?) = signedWith(byteArrayOf(1), installer = installer).store
        assertEquals("F-Droid", store("org.fdroid.fdroid"))
        assertEquals("Obtainium", store("dev.imranr.obtainium"))
        assertEquals("com.example.store", store("com.example.store"))
        assertNull(store("com.google.android.packageinstaller"))
        assertNull(store(null))
    }

    @Test fun aboutShowsAReleaseCopy() {
        show(InstallOrigin("F-Droid", InstallOrigin.RELEASE_CERTIFICATE))
        compose.onNodeWithText("Installed from F-Droid.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Signed with Pagoda’s release key.").assertExists()
        compose.onNodeWithText(InstallOrigin.RELEASE_CERTIFICATE).assertDoesNotExist()
        compose.onNodeWithText("Details").performScrollTo().performClick()
        compose.onNodeWithText(InstallOrigin.RELEASE_CERTIFICATE).performScrollTo().assertIsDisplayed()
        capture("release")
    }

    @Test @Config(qualifiers = "en-rUS-w360dp-h740dp-notnight-xhdpi") fun aboutWarnsAboutAnotherKey() {
        show(InstallOrigin(null, "0".repeat(64)), dark = false)
        compose.onNodeWithText("Installed from an APK file.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Signed with Pagoda’s release key.").assertDoesNotExist()
        compose.onNodeWithText("Not signed with Pagoda’s release key.", substring = true).performScrollTo().assertIsDisplayed()
        capture("other")
    }

    private fun show(origin: InstallOrigin, dark: Boolean = true) =
        compose.setContent { HydrogenAITheme(darkTheme = dark) { AboutSheet({}, {}, {}, {}, origin) } }

    private fun capture(name: String) {
        val folder = File("../ci-results").takeIf { it.isDirectory }?.resolve("about")?.apply { mkdirs() } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            File(folder, "$name.png").outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
}
