package com.jtn.opentaskmanager.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

internal class AndroidApkInspector(context: Context) : ApkInspector {
    private val packages = context.packageManager
    private val ownName = context.packageName

    override fun archive(apk: File): ApkMetadata? {
        val flags = archiveFlags(Build.VERSION.SDK_INT)
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            packages.getPackageArchiveInfo(apk.path, flags)
        }
        return info?.metadata()
    }

    override fun installed(): ApkMetadata? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            packages.getPackageInfo(ownName, flags)
        } else {
            packages.getPackageInfo(ownName, PackageManager.GET_SIGNING_CERTIFICATES)
        }.metadata()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun PackageInfo.metadata(): ApkMetadata? {
        val app = applicationInfo ?: return null
        // The certificates in use now. Earlier ones of a rotated key are not good enough.
        val certificates = signingInfo?.apkContentsSigners ?: return null
        return ApkMetadata(
            packageName = packageName,
            versionCode = longVersionCode,
            versionName = versionName,
            minSdk = app.minSdkVersion,
            signers = certificates.map { signature ->
                MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).toHexString()
            },
        )
    }

    internal companion object {
        /** The value of PackageManager.GET_SIGNATURES, which is deprecated. */
        private const val READ_SIGNATURES = 0x40

        /**
         * Android 10 reads the certificates of an APK file only when it is asked for the old
         * signatures too. Later versions read them for GET_SIGNING_CERTIFICATES alone.
         */
        fun archiveFlags(sdk: Int): Int = if (sdk < Build.VERSION_CODES.R) {
            PackageManager.GET_SIGNING_CERTIFICATES or READ_SIGNATURES
        } else {
            PackageManager.GET_SIGNING_CERTIFICATES
        }
    }
}
