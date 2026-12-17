package com.example.domain.analysis

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.core.security.InputSanitizer
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.ApkInspectionMetadata
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

object ApkAnalyzer {

    internal const val MAX_APK_BYTES = 150L * 1024L * 1024L // 150 MB safety bound
    internal const val MIN_APK_BYTES = 128L
    private const val STALE_TEMP_AGE_MS = 60L * 60L * 1000L // 1 hour

    private val zipLocalHeaderMagic = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    private val highRiskPermissionsMap = mapOf(
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to "Can observe screen text and perform taps across apps.",
        "android.permission.RECEIVE_SMS" to "Can read incoming SMS messages, including banking OTPs.",
        "android.permission.READ_SMS" to "Can read stored SMS history, including OTPs and alerts.",
        "android.permission.SEND_SMS" to "Can send SMS messages without user interaction.",
        "android.permission.SYSTEM_ALERT_WINDOW" to "Can draw overlays over banking or login screens.",
        "android.permission.REQUEST_INSTALL_PACKAGES" to "Can prompt or stage installation of additional APK files.",
        "android.permission.BIND_DEVICE_ADMIN" to "Can lock device or resist uninstallation if granted admin.",
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" to "Can read all notifications, including OTP previews.",
        "android.permission.READ_CALL_LOG" to "Can read incoming and outgoing call history.",
        "android.permission.RECORD_AUDIO" to "Can record microphone audio.",
        "android.permission.CAMERA" to "Can capture photos or video.",
        "android.permission.READ_CONTACTS" to "Can read saved phone contacts."
    )

    fun listVisibleLauncherApps(context: Context): List<ApkInspectionMetadata> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val seenPackages = hashSetOf<String>()
        val results = mutableListOf<ApkInspectionMetadata>()
        for (ri in resolveInfos) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (!seenPackages.add(pkg)) continue
            inspectInstalledPackage(context, pkg)?.let { results.add(it) }
        }
        return results.sortedBy { it.appName.lowercase() }
    }

    fun inspectInstalledPackage(context: Context, packageName: String): ApkInspectionMetadata? {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0

        val pkgInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
        } catch (_: Exception) {
            null
        } ?: return null

        val installer = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(packageName).installingPackageName ?: "Unknown / sideloaded"
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName) ?: "Unknown / sideloaded"
            }
        } catch (_: Exception) {
            "Unavailable"
        }

        return extractMetadata(
            pm = pm,
            pkgInfo = pkgInfo,
            sha256 = "N/A (installed package)",
            installerSource = installer,
            sourceType = "INSTALLED_APP"
        )
    }

    suspend fun inspectApkUri(context: Context, uri: Uri): Result<ApkInspectionMetadata> = withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return@withContext Result.failure(
                IllegalArgumentException("Unsupported file source. Select an APK through the Android document picker.")
            )
        }

        var tempFile: File? = null
        try {
            val cr = context.contentResolver
            val tempDir = File(context.cacheDir, "apk_inspect").apply { mkdirs() }
            cleanupStaleTempFiles(tempDir)
            tempFile = File.createTempFile("inspect_", ".apk", tempDir)

            val copyResult = cr.openInputStream(uri)?.use { input ->
                copyAndValidateApkStream(input, tempFile, MAX_APK_BYTES)
            } ?: return@withContext Result.failure(
                IllegalArgumentException("Unable to read selected APK file.")
            )

            val (_, sha256) = copyResult.getOrElse { err ->
                return@withContext Result.failure(err)
            }

            val pm = context.packageManager
            val flags = PackageManager.GET_PERMISSIONS or
                PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0

            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(tempFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(tempFile.absolutePath, flags)
            } ?: return@withContext Result.failure(
                IllegalArgumentException("Unsupported or corrupted APK archive.")
            )

            pkgInfo.applicationInfo?.apply {
                sourceDir = tempFile.absolutePath
                publicSourceDir = tempFile.absolutePath
            }

            val meta = extractMetadata(
                pm = pm,
                pkgInfo = pkgInfo,
                sha256 = sha256,
                installerSource = "Uninstalled APK file",
                sourceType = "APK_FILE"
            )
            Result.success(meta)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try {
                tempFile?.delete()
            } catch (_: Exception) {
            }
        }
    }

    internal fun copyAndValidateApkStream(
        input: InputStream,
        destFile: File,
        maxBytes: Long = MAX_APK_BYTES
    ): Result<Pair<Long, String>> {
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L
        var checkedMagic = false

        destFile.outputStream().use { output ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break

                if (!checkedMagic) {
                    if (read < zipLocalHeaderMagic.size ||
                        buffer[0] != zipLocalHeaderMagic[0] ||
                        buffer[1] != zipLocalHeaderMagic[1] ||
                        buffer[2] != zipLocalHeaderMagic[2] ||
                        buffer[3] != zipLocalHeaderMagic[3]
                    ) {
                        return Result.failure(
                            IllegalArgumentException("Selected file does not have a valid ZIP/APK archive header.")
                        )
                    }
                    checkedMagic = true
                }

                totalBytes += read
                if (totalBytes > maxBytes) {
                    return Result.failure(
                        IllegalArgumentException("APK file exceeds inspection size limit.")
                    )
                }
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
            }
        }

        if (totalBytes == 0L || totalBytes < MIN_APK_BYTES) {
            return Result.failure(
                IllegalArgumentException("Selected file is empty or too small to be a valid APK.")
            )
        }

        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        return Result.success(totalBytes to sha256)
    }

    internal fun cleanupStaleTempFiles(tempDir: File, nowMs: Long = System.currentTimeMillis()) {
        if (!tempDir.exists() || !tempDir.isDirectory) return
        tempDir.listFiles()?.forEach { child ->
            if (nowMs - child.lastModified() > STALE_TEMP_AGE_MS) {
                runCatching { child.delete() }
            }
        }
    }

    private fun extractMetadata(
        pm: PackageManager,
        pkgInfo: PackageInfo,
        sha256: String,
        installerSource: String,
        sourceType: String
    ): ApkInspectionMetadata {
        val appInfo = pkgInfo.applicationInfo
        val safePkg = InputSanitizer.sanitizeInput(pkgInfo.packageName, 160)
        val appLabel = try {
            InputSanitizer.sanitizeInput(
                appInfo?.loadLabel(pm)?.toString().orEmpty(),
                120
            ).ifBlank { safePkg }
        } catch (_: Exception) {
            safePkg
        }

        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }

        val requested = pkgInfo.requestedPermissions?.map { InputSanitizer.sanitizeInput(it, 160) }.orEmpty()
        val reqFlags = pkgInfo.requestedPermissionsFlags
        val granted = if (reqFlags != null && sourceType == "INSTALLED_APP") {
            requested.filterIndexed { index, _ ->
                index < reqFlags.size && (reqFlags[index] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            }
        } else {
            emptyList()
        }

        val exportedCount = (pkgInfo.activities?.count { it.exported } ?: 0) +
            (pkgInfo.services?.count { it.exported } ?: 0) +
            (pkgInfo.receivers?.count { it.exported } ?: 0)

        val isDebuggable = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val highRisk = requested.filter { highRiskPermissionsMap.containsKey(it) }

        val signingSummary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val certs = pkgInfo.signingInfo?.apkContentsSigners?.size ?: 0
            if (certs > 0) "$certs signing certificate(s) present" else "No signing certificate metadata parsed"
        } else {
            "Signing metadata requires Android 9+"
        }

        return ApkInspectionMetadata(
            appName = appLabel,
            packageName = safePkg,
            versionName = InputSanitizer.sanitizeInput(pkgInfo.versionName ?: "Unknown", 64),
            versionCode = versionCode,
            targetSdk = appInfo?.targetSdkVersion ?: 0,
            minSdk = appInfo?.minSdkVersion ?: 0,
            sha256 = sha256,
            installerSource = InputSanitizer.sanitizeInput(installerSource, 120),
            isDebuggable = isDebuggable,
            exportedComponentsCount = exportedCount,
            requestedPermissions = requested,
            grantedPermissions = granted,
            highRiskPermissions = highRisk,
            signingInfoSummary = signingSummary,
            sourceType = sourceType
        )
    }

    fun analyzeMetadata(meta: ApkInspectionMetadata, isOffline: Boolean): AnalysisResult {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val observed = mutableListOf<String>()
        val inferred = mutableListOf<String>()
        val categories = mutableListOf<String>()
        var riskScore = 0

        val safeAppName = InputSanitizer.sanitizeInput(meta.appName, 80)
        val safePkg = InputSanitizer.sanitizeInput(meta.packageName, 120)

        observed.add("App: $safeAppName ($safePkg), version ${meta.versionName} (${meta.versionCode}).")
        observed.add("Target SDK: ${meta.targetSdk}, Installer source: ${meta.installerSource}.")

        if (meta.sourceType == "APK_FILE") {
            observed.add("This is an uninstalled APK file (SHA-256: ${meta.sha256.take(16)}…). Sideloaded APKs from WhatsApp or Telegram are a primary source of banking malware in India.")
            categories.add("Sideloaded APK risk")
            riskScore += 2
        } else if (meta.installerSource.contains("Unknown", ignoreCase = true) ||
            meta.installerSource.contains("packageinstaller", ignoreCase = true)
        ) {
            observed.add("Installed outside the official Play Store (${meta.installerSource}).")
            categories.add("Non-store installation source")
            riskScore += 1
        }

        if (meta.isDebuggable) {
            observed.add("Application is marked debuggable (unusual for genuine consumer apps).")
            categories.add("Debuggable build configuration")
            riskScore += 2
        }

        if (meta.targetSdk in 1..28) {
            observed.add("Targets older Android SDK (${meta.targetSdk}), bypassing modern permission protections.")
            riskScore += 1
        }

        val reqSet = meta.requestedPermissions.toSet()
        val hasSms = reqSet.contains("android.permission.RECEIVE_SMS") || reqSet.contains("android.permission.READ_SMS")
        val hasAccessibility = reqSet.contains("android.permission.BIND_ACCESSIBILITY_SERVICE")
        val hasOverlay = reqSet.contains("android.permission.SYSTEM_ALERT_WINDOW")
        val hasInstall = reqSet.contains("android.permission.REQUEST_INSTALL_PACKAGES")
        val hasNotif = reqSet.contains("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE")
        val hasInternet = reqSet.contains("android.permission.INTERNET")

        if (hasSms && hasInternet) {
            observed.add("Requests both SMS reading/receiving and Internet access (can forward banking OTPs if misused).")
            categories.add("OTP / SMS interception capability")
            riskScore += 3
        }
        if (hasAccessibility && (hasOverlay || hasInternet)) {
            observed.add("Requests Accessibility Service alongside overlay/network permissions—a common pattern in banking trojans and fake support apps.")
            categories.add("Accessibility & overlay abuse risk")
            riskScore += 3
        }
        if (hasInstall && meta.sourceType == "APK_FILE") {
            observed.add("Sideloaded APK also requests permission to install additional packages.")
            categories.add("Dropper / secondary install risk")
            riskScore += 2
        }
        if (hasNotif && hasInternet) {
            observed.add("Requests Notification Listener access, which can observe OTPs shown in notifications.")
            riskScore += 2
        }

        for (perm in meta.highRiskPermissions.take(6)) {
            val shortName = perm.substringAfterLast('.')
            val explanation = highRiskPermissionsMap[perm] ?: "Sensitive Android capability."
            val grantStatus = if (meta.sourceType == "INSTALLED_APP") {
                if (meta.grantedPermissions.contains(perm)) "GRANTED" else "Requested (not currently granted)"
            } else {
                "Requested in manifest"
            }
            observed.add("Permission $shortName [$grantStatus]: $explanation")
        }

        if (meta.highRiskPermissions.isNotEmpty()) {
            inferred.add("Powerful permissions alone do not prove an app is malicious (for example, antivirus or screen-reader utilities need them), but unexpected apps asking for SMS, Accessibility, or Overlay access deserve caution.")
        }

        val assessment = when {
            riskScore >= 4 -> AssessmentLevel.HIGH_RISK
            riskScore >= 2 -> AssessmentLevel.POTENTIAL_RISK
            else -> AssessmentLevel.NO_OBVIOUS_RISK
        }

        return AnalysisResult(
            analysisId = id,
            contentType = AnalysisType.APPLICATION_APK,
            sanitizedTitle = "$safeAppName ($safePkg)",
            assessment = assessment,
            threatCategories = categories.distinct(),
            summary = when (assessment) {
                AssessmentLevel.HIGH_RISK -> "High-risk permission combination or sideloaded APK warning signs found. Do not install or keep this app unless you fully trust its publisher."
                AssessmentLevel.POTENTIAL_RISK -> "Some sensitive permissions or non-store installation indicators were found. Review why the app needs them."
                else -> "No high-risk permission combinations were detected in local metadata. Always verify the publisher before trusting an app."
            },
            whyItMatters = "Fake bank KYC, loan, and courier APKs ask for SMS, Notification, or Accessibility permissions to steal OTPs and control banking apps.",
            observedIndicators = observed,
            inferredIndicators = inferred,
            recommendedActions = buildList {
                if (meta.sourceType == "APK_FILE") {
                    add("Do NOT install APK files received on WhatsApp, Telegram, or SMS links.")
                }
                add("If you already installed a suspicious app, open Android Settings > Apps, revoke Accessibility/Device Admin if enabled, and uninstall it.")
                add("Install banking and utility apps only from the official Google Play Store.")
            },
            verificationSteps = listOf(
                "Check the package name ($safePkg) against the official developer listed on Google Play.",
                "Review granted permissions in Android Settings > Apps > Permissions."
            ),
            limitations = listOf(
                "LR inspects static metadata and Android permissions locally; it never installs, executes, or uploads APKs.",
                "Static metadata inspection is not a full binary antivirus or signature malware scan."
            ),
            evidenceSources = listOf("Android PackageManager local metadata inspector"),
            extractedArtifacts = listOf(
                "Package: $safePkg",
                "Target SDK: ${meta.targetSdk}",
                "Signing: ${meta.signingInfoSummary}",
                "SHA-256: ${meta.sha256}"
            ),
            technicalDetails = buildString {
                appendLine("Source: ${meta.sourceType}")
                appendLine("Installer: ${meta.installerSource}")
                appendLine("Debuggable: ${meta.isDebuggable}")
                appendLine("Exported components: ${meta.exportedComponentsCount}")
                appendLine("Requested permissions (${meta.requestedPermissions.size}): ${meta.requestedPermissions.joinToString(", ")}")
                if (meta.sourceType == "INSTALLED_APP") {
                    appendLine("Granted permissions (${meta.grantedPermissions.size}): ${meta.grantedPermissions.joinToString(", ")}")
                }
            },
            processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = now
        )
    }
}
