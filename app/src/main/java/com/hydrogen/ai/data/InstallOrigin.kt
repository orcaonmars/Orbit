package com.hydrogen.ai.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/** Where this copy of Pagoda came from and who signed it, as Android tells it. Nothing is sent anywhere. */
internal data class InstallOrigin(
    /** The store's name, or null for an APK file that was opened or sent over by a computer. */
    val store: String?,
    /** SHA-256 of the certificate this copy is signed with, or null when Android gave none or more than one. */
    val certificate: String?
) {
    val signedByOrbit get() = certificate == RELEASE_CERTIFICATE

    companion object {
        /** The certificate of every release, the same as in SECURITY.md. */
        const val RELEASE_CERTIFICATE = "109d4c786e18c81137accd7469dce7a24e6c1f66cd441661389808f06a479cf0"

        private val stores = mapOf(
            "com.android.vending" to "Google Play", "org.fdroid.fdroid" to "F-Droid", "org.fdroid.basic" to "F-Droid",
            "dev.imranr.obtainium" to "Obtainium", "dev.imranr.obtainium.fdroid" to "Obtainium"
        )
        /** Android's own page for opening an APK file, and the shell a computer uses. */
        private val files = setOf("com.google.android.packageinstaller", "com.android.packageinstaller", "com.android.shell")

        fun read(context: Context): InstallOrigin {
            val apps = context.packageManager
            return InstallOrigin(store(apps, installer(apps, context.packageName)), certificate(apps, context.packageName))
        }

        private fun installer(apps: PackageManager, name: String): String? = try {
            if (Build.VERSION.SDK_INT >= 30) apps.getInstallSourceInfo(name).installingPackageName
            else @Suppress("DEPRECATION") apps.getInstallerPackageName(name)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun store(apps: PackageManager, installer: String?): String? {
            if (installer.isNullOrBlank() || installer in files) return null
            // Another app may call itself anything, so its package name is shown and not its label.
            return stores[installer] ?: installer
        }

        private fun certificate(apps: PackageManager, name: String): String? = try {
            val signers = if (Build.VERSION.SDK_INT >= 28) {
                apps.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION") apps.getPackageInfo(name, PackageManager.GET_SIGNATURES).signatures
            }
            signers?.singleOrNull()?.toByteArray()?.let { bytes ->
                MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }
}
