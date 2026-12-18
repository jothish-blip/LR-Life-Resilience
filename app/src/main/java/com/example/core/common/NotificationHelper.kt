package com.example.core.common

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.core.firebase.FirebaseProvider
import com.example.data.remote.CloudUserRepository
import com.example.data.remote.ProfileFetchResult
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AssessmentLevel
import java.util.concurrent.TimeUnit

object LrNotificationHelper {

    const val CHANNEL_SECURITY_ALERTS = "lr_security_alerts"
    const val CHANNEL_ANALYSIS_UPDATES = "lr_analysis_updates"
    const val CHANNEL_SAFETY_REMINDERS = "lr_safety_reminders"

    // Legacy aliases preserved for compatibility
    const val CHANNEL_ID = CHANNEL_SAFETY_REMINDERS
    const val CHANNEL_ANALYSIS = CHANNEL_ANALYSIS_UPDATES

    const val REMINDER_WORK_NAME = "lr_periodic_safety_reminder"

    const val EXTRA_NOTIFICATION_DESTINATION = "lr_extra_notification_destination"
    const val EXTRA_NOTIFICATION_ANALYSIS_ID = "lr_extra_notification_analysis_id"
    const val EXTRA_NOTIFICATION_UID = "lr_extra_notification_uid"

    const val DEST_NOTIFICATIONS = "notifications"
    const val DEST_ACTIVITY = "activity"
    const val DEST_SAFETY = "safety"
    const val DEST_ANALYZE = "analyze"
    const val DEST_RESULT = "result"

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val channels = listOf(
                NotificationChannel(
                    CHANNEL_SECURITY_ALERTS,
                    "High-Risk Security Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts for high-risk scam detections and account security notices."
                },
                NotificationChannel(
                    CHANNEL_ANALYSIS_UPDATES,
                    "Analysis Updates",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Status updates for safety analyses and cloud sync."
                },
                NotificationChannel(
                    CHANNEL_SAFETY_REMINDERS,
                    "Digital Safety Reminders",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Periodic phishing and payment fraud awareness reminders."
                }
            )
            channels.forEach { nm.createNotificationChannel(it) }
        }
    }

    fun buildTapIntent(
        context: Context,
        destination: String,
        analysisId: String? = null,
        targetUid: String? = null
    ): Intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_NOTIFICATION_DESTINATION, destination)
        if (!analysisId.isNullOrBlank()) {
            putExtra(EXTRA_NOTIFICATION_ANALYSIS_ID, analysisId)
        }
        if (!targetUid.isNullOrBlank()) {
            putExtra(EXTRA_NOTIFICATION_UID, targetUid)
        }
    }

    fun createTapPendingIntent(
        context: Context,
        requestCode: Int,
        destination: String,
        analysisId: String? = null,
        targetUid: String? = null
    ): PendingIntent {
        val intent = buildTapIntent(context, destination, analysisId, targetUid)
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun postNotification(
        context: Context,
        id: Int,
        title: String,
        body: String,
        channelId: String = CHANNEL_SAFETY_REMINDERS,
        destination: String = DEST_NOTIFICATIONS,
        analysisId: String? = null,
        targetUid: String? = null
    ): Boolean {
        ensureNotificationChannels(context)
        if (!hasNotificationPermission(context)) {
            return false
        }
        if (!targetUid.isNullOrBlank()) {
            val activeUid = runCatching { FirebaseProvider.auth(context).currentUser?.uid }.getOrNull()
            if (activeUid != targetUid) {
                return false
            }
        }
        val priority = if (channelId == CHANNEL_SECURITY_ALERTS) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }
        val tapIntent = createTapPendingIntent(context, id, destination, analysisId, targetUid)
        val publicVersion = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_lr_shield)
            .setContentTitle("LR Security Update")
            .setContentText("Open LR to view details")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_lr_shield)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(tapIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun postSecurityAlert(
        context: Context,
        title: String,
        body: String,
        destination: String = DEST_NOTIFICATIONS,
        analysisId: String? = null,
        targetUid: String? = null
    ): Boolean {
        val id = (System.currentTimeMillis() % 100_000).toInt() + 2000
        return postNotification(
            context = context,
            id = id,
            title = title,
            body = body,
            channelId = CHANNEL_SECURITY_ALERTS,
            destination = destination,
            analysisId = analysisId,
            targetUid = targetUid
        )
    }

    fun postAnalysisNotification(
        context: Context,
        result: AnalysisResult,
        targetUid: String? = null
    ): Boolean {
        val isHighRisk = result.assessment == AssessmentLevel.HIGH_RISK
        val channel = if (isHighRisk) CHANNEL_SECURITY_ALERTS else CHANNEL_ANALYSIS_UPDATES
        val title = when (result.assessment) {
            AssessmentLevel.HIGH_RISK -> "High-risk safety alert ready"
            AssessmentLevel.POTENTIAL_RISK -> "Caution advised on recent check"
            else -> "Safety check complete"
        }
        val body = when (result.assessment) {
            AssessmentLevel.HIGH_RISK -> "Open LR to review this high-risk assessment privately."
            AssessmentLevel.POTENTIAL_RISK -> "Open LR to review safety guidance privately."
            else -> "Open LR to view your safety assessment."
        }
        val destination = if (result.analysisId.isNotBlank()) DEST_RESULT else DEST_ACTIVITY
        val id = (result.analysisId.hashCode() and 0x7FFF) + 3000
        return postNotification(
            context = context,
            id = id,
            title = title,
            body = body,
            channelId = channel,
            destination = destination,
            analysisId = result.analysisId,
            targetUid = targetUid
        )
    }

    fun cancelAllNotifications(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancelAll()
        } catch (_: Exception) {
        }
    }

    fun scheduleSafetyReminder(context: Context) {
        ensureNotificationChannels(context)
        val request = PeriodicWorkRequestBuilder<LrSafetyReminderWorker>(
            7, TimeUnit.DAYS
        ).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            REMINDER_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun scheduleSafetyReminder(context: Context, enabled: Boolean) {
        if (enabled) scheduleSafetyReminder(context) else cancelSafetyReminders(context)
    }

    fun cancelSafetyReminders(context: Context) {
        try {
            WorkManager.getInstance(context).cancelUniqueWork(REMINDER_WORK_NAME)
        } catch (_: Exception) {
        }
    }

    fun clearAccountNotifications(context: Context) {
        cancelSafetyReminders(context)
        cancelAllNotifications(context)
    }
}

class LrSafetyReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val currentUser = runCatching {
            FirebaseProvider.auth(applicationContext).currentUser
        }.getOrNull() ?: return Result.success()

        val targetUid = currentUser.uid
        if (targetUid.isBlank()) return Result.success()

        val cloudRepo = CloudUserRepository(applicationContext)
        val profileRes = cloudRepo.fetchUserProfileDetailed(targetUid)
        if (profileRes !is ProfileFetchResult.Found ||
            profileRes.profile.accountStatus.equals("DELETING", ignoreCase = true)
        ) {
            return Result.success()
        }

        val prefs = cloudRepo.fetchPreferences(targetUid).getOrNull() ?: return Result.success()
        if (!prefs.notificationsEnabled || !prefs.safetyRemindersEnabled) {
            return Result.success()
        }

        val currentUidAfterFetch = runCatching {
            FirebaseProvider.auth(applicationContext).currentUser?.uid
        }.getOrNull()
        if (currentUidAfterFetch != targetUid) {
            return Result.success()
        }

        val tips = listOf(
            "Reminder: Never enter your UPI PIN or scan a QR code to receive money or refunds.",
            "Reminder: Genuine banks and authorities never ask you to share an OTP or stay on a 'digital arrest' video call.",
            "Reminder: Review WhatsApp Linked Devices and Google Security activity periodically inside LR Safety."
        )
        val tip = tips[(System.currentTimeMillis() / 86_400_000L % tips.size).toInt()]
        LrNotificationHelper.postNotification(
            context = applicationContext,
            id = 1001,
            title = "LR Digital Safety Check",
            body = tip,
            channelId = LrNotificationHelper.CHANNEL_SAFETY_REMINDERS,
            destination = LrNotificationHelper.DEST_SAFETY,
            targetUid = targetUid
        )
        return Result.success()
    }
}
