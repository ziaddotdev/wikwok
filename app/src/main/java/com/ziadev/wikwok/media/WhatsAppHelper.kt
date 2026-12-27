package com.ziadev.wikwok.media

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.ziadev.wikwok.validation.WhatsAppSpecs
import java.io.File

data class WhatsAppStatus(
    val isInstalled: Boolean,
    val packageName: String?,
    val versionName: String?,
    val supportsSoundStickers: Boolean,
)

object CacheManager {
    private const val TEMP_DIR_NAME = "wikwok_temp"

    fun tempDir(context: Context): File = File(context.cacheDir, TEMP_DIR_NAME).apply { mkdirs() }

    /**
     * Sweeps all temporary export/encode cache files. Called on every app start and after export.
     */
    fun sweepTempCache(context: Context): Long {
        var freedBytes = 0L
        val dirs = listOf(tempDir(context), context.cacheDir)
        for (dir in dirs) {
            if (!dir.exists()) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (dir == context.cacheDir && child.name != TEMP_DIR_NAME && !child.name.endsWith(".tmp")) continue
                freedBytes += calculateSize(child)
                child.deleteRecursively()
            }
        }
        return freedBytes
    }

    private fun calculateSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { calculateSize(it) } ?: 0L
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
            else -> String.format("%.1f MB", bytes / (1024f * 1024f))
        }
    }
}

object WhatsAppHelper {

    fun checkInstalledStatus(context: Context): WhatsAppStatus {
        val pm = context.packageManager
        for (pkg in listOf(WhatsAppSpecs.WA_PACKAGE, WhatsAppSpecs.WA_BUSINESS_PACKAGE)) {
            val versionName = try {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                info.versionName
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
            if (versionName != null) {
                return WhatsAppStatus(
                    isInstalled = true,
                    packageName = pkg,
                    versionName = versionName,
                    supportsSoundStickers = WhatsAppSpecs.supportsSoundStickersAndroid(versionName),
                )
            }
        }
        return WhatsAppStatus(
            isInstalled = false,
            packageName = null,
            versionName = null,
            supportsSoundStickers = false,
        )
    }

    fun buildEnableStickerPackIntent(
        context: Context,
        packId: String,
        packName: String,
        targetPackage: String? = null,
    ): Intent {
        return Intent(WhatsAppSpecs.WA_ENABLE_PACK_ACTION).apply {
            putExtra(WhatsAppSpecs.EXTRA_PACK_ID, packId)
            putExtra(WhatsAppSpecs.EXTRA_PACK_AUTHORITY, "${context.packageName}.stickercontentprovider")
            putExtra(WhatsAppSpecs.EXTRA_PACK_NAME, packName)
            if (targetPackage != null) {
                setPackage(targetPackage)
            }
        }
    }
}
