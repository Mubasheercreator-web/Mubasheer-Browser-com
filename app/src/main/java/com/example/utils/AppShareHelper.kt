package com.example.utils

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.core.content.FileProvider
import com.example.BuildConfig
import java.io.File
import java.util.Locale

data class AppShareCheckResult(
    val isDebugBuild: Boolean,
    val isSplitApkInstall: Boolean,
    val apkSizeMb: Double,
    val shareMessage: String,
    val officialDownloadUrl: String,
)

/**
 * Safely shares **Mubasheer Browser** via:
 * 1. Official download website link (`Mubasheer Technologies`) with version, size & install notes.
 * 2. Scoped `FileProvider` APK sharing ONLY when the installed build is a standalone,
 *    release-signed APK (strictly blocks debug builds and warns on split-APK Play Store installs).
 */
object AppShareHelper {
    const val OFFICIAL_WEBSITE_URL = "https://mubasheertech.pages.dev/mubasheer-browser.html"

    fun inspectAppForSharing(context: Context): AppShareCheckResult {
        val isDebug = isDebuggable(context)
        val isSplit = isSplitApkInstall(context)
        val apkSizeBytes = runCatching {
            val base = File(context.applicationInfo.sourceDir).length()
            val splits = context.applicationInfo.splitSourceDirs
                ?.sumOf { runCatching { File(it).length() }.getOrDefault(0L) }
                ?: 0L
            base + splits
        }.getOrDefault(0L)
        val sizeMb = apkSizeBytes / (1024.0 * 1024.0)
        val message = buildShareMessage(
            versionName = BuildConfig.VERSION_NAME,
            sizeMb = sizeMb,
            officialUrl = OFFICIAL_WEBSITE_URL,
        )
        return AppShareCheckResult(
            isDebugBuild = isDebug,
            isSplitApkInstall = isSplit,
            apkSizeMb = sizeMb,
            shareMessage = message,
            officialDownloadUrl = OFFICIAL_WEBSITE_URL,
        )
    }

    fun isDebuggable(context: Context): Boolean {
        return (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    fun isSplitApkInstall(context: Context): Boolean {
        return !context.applicationInfo.splitSourceDirs.isNullOrEmpty()
    }

    fun buildShareMessage(
        versionName: String,
        sizeMb: Double,
        officialUrl: String = OFFICIAL_WEBSITE_URL,
    ): String {
        val sizeLabel = if (sizeMb > 0.1) String.format(Locale.US, "%.1f MB", sizeMb) else "Lightweight"
        return """
            Try Mubasheer Browser v$versionName ($sizeLabel) by Mubasheer Technologies!
            Fast everyday browsing, offline novel chapter saving, VPN-compatible downloads, reader themes, and music discovery.

            Official download & verification page:
            $officialUrl

            Install tip: Always download from the official page above (or Google Play when published) and verify the SHA-256 checksum.
        """.trimIndent()
    }

    fun shareOfficialLink(context: Context) {
        val info = inspectAppForSharing(context)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Mubasheer Browser v${BuildConfig.VERSION_NAME}")
            putExtra(Intent.EXTRA_TEXT, info.shareMessage)
        }
        context.startActivity(Intent.createChooser(intent, "Share Mubasheer Browser"))
    }

    /**
     * Copies the installed standalone release APK to `cache/shared/` and launches a WhatsApp /
     * Android 11+ compatible share chooser with `ClipData` and explicit read URI permission grants.
     *
     * Refuses debug builds (never distributes unsigned/debug APKs) and split-APK installs
     * (where `sourceDir` only contains `base.apk`, which would fail to install on another phone).
     */
    fun shareReleaseApkIfAllowed(context: Context): Result<Unit> {
        if (isDebuggable(context)) {
            return Result.failure(
                IllegalStateException(
                    "Direct APK sharing is disabled for debug builds. Share the official download link instead, or install a release-signed build.",
                ),
            )
        }
        if (isSplitApkInstall(context)) {
            return Result.failure(
                IllegalStateException(
                    "This copy was installed as a split App Bundle, so sharing its base APK alone would not install. Share the official download link instead.",
                ),
            )
        }
        return runCatching {
            val sourceApk = File(context.applicationInfo.sourceDir)
            check(sourceApk.exists() && sourceApk.length() > 0L) { "Installed APK file not accessible." }
            val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
            // Clean up stale APK copies from previous versions to keep cache lean
            val targetName = "MubasheerBrowser-v${BuildConfig.VERSION_NAME}.apk"
            sharedDir.listFiles()?.forEach { old ->
                if (old.name.startsWith("MubasheerBrowser-") && old.name.endsWith(".apk") && old.name != targetName) {
                    old.delete()
                }
            }
            val destApk = File(sharedDir, targetName)
            if (!destApk.exists() || destApk.length() != sourceApk.length()) {
                sourceApk.copyTo(destApk, overwrite = true)
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                destApk,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Mubasheer Browser v${BuildConfig.VERSION_NAME}")
                putExtra(Intent.EXTRA_TEXT, inspectAppForSharing(context).shareMessage)
                clipData = ClipData.newRawUri("Mubasheer Browser APK", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share Mubasheer Browser APK").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
        }
    }
}
