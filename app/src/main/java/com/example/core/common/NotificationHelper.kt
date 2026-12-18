package com.example.core.common

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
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
import com.example.R
import java.util.concurrent.TimeUnit

object LrNotificationHelper {
    const val CHANNEL_REMINDERS = "lr_safety_reminders"
    const val CHANNEL_ANALYSIS = "lr_analysis_updates"
    private const val REMINDER_WORK_NAME = "lr_weekly_safety_reminder"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val reminders = NotificationChannel(
                CHANNEL_REMINDERS,
                "Safety Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "User-requested periodic digital safety reminders."
            }
            val analysis = NotificationChannel(
                CHANNEL_ANALYSIS,
                "Analysis Updates",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Notifications when requested analysis tasks finish."
            }
            manager.createNotificationChannel(reminders)
            manager.createNotificationChannel(analysis)
        }
    }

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

    fun postNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked
        }
    }

    fun scheduleSafetyReminder(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<SafetyReminderWorker>(7, TimeUnit.DAYS)
                .build()
            wm.enqueueUniquePeriodicWork(
                REMINDER_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            wm.cancelUniqueWork(REMINDER_WORK_NAME)
        }
    }

    fun clearAccountNotifications(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(REMINDER_WORK_NAME)
        }
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).cancelAll()
        }
    }
}

class SafetyReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        LrNotificationHelper.postNotification(
            context = applicationContext,
            channelId = LrNotificationHelper.CHANNEL_REMINDERS,
            notificationId = 1001,
            title = "LR Safety Check-in",
            body = "Review your WhatsApp 2-step verification and unknown app permissions periodically. Check before you trust."
        )
        return Result.success()
    }
}
