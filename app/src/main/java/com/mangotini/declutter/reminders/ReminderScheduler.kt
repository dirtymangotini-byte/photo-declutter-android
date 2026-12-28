package com.mangotini.declutter.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.mangotini.declutter.MainActivity
import com.mangotini.declutter.R
import com.mangotini.declutter.analysis.ReviewCalendar
import com.mangotini.declutter.data.AppSettings
import com.mangotini.declutter.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.YearMonth
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Schedules one reminder at a time for 09:00 on the chosen local day. */
class ReminderScheduler(private val context: Context) {

    fun scheduleNext(dayOfMonth: Int, now: ZonedDateTime = ZonedDateTime.now()) {
        val triggerAt = ReviewCalendar.nextReminderAt(now, dayOfMonth)
        val targetMonth = ReviewCalendar.targetMonthForReminder(triggerAt).toString()
        val delayMs = (triggerAt.toInstant().toEpochMilli() - now.toInstant().toEpochMilli()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_TARGET_MONTH to targetMonth))
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    fun apply(enabled: Boolean, dayOfMonth: Int, now: ZonedDateTime = ZonedDateTime.now()) {
        if (enabled) scheduleNext(dayOfMonth, now) else cancel()
    }

    /** On app open, keep an already queued reminder instead of resetting its date. */
    fun ensureScheduled(dayOfMonth: Int, now: ZonedDateTime = ZonedDateTime.now()) {
        val infos = WorkManager.getInstance(context).getWorkInfosForUniqueWork(UNIQUE_WORK_NAME).get()
        val active = infos.any { info ->
            info.state == androidx.work.WorkInfo.State.ENQUEUED ||
                info.state == androidx.work.WorkInfo.State.RUNNING ||
                info.state == androidx.work.WorkInfo.State.BLOCKED
        }
        if (!active) scheduleNext(dayOfMonth, now)
    }

    companion object {
        const val UNIQUE_WORK_NAME = "monthly-photo-review-reminder"
        const val TAG = "monthly-photo-review-reminder"
    }
}

class ReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : Worker(appContext, params) {
    override fun doWork(): Result {
        val context = applicationContext
        val settings = runBlocking(Dispatchers.IO) {
            SettingsRepository(context).settings.first()
        }
        if (!settings.reminderEnabled) return Result.success()

        val now = ZonedDateTime.now()
        val targetMonth = inputData.getString(KEY_TARGET_MONTH)
            ?: ReviewCalendar.targetMonthForReminder(now).toString()
        ReminderNotifier.show(context, targetMonth)
        ReminderScheduler(context).scheduleNext(settings.reminderDay, now)
        return Result.success()
    }

    companion object {
        const val KEY_TARGET_MONTH = "target_month"
    }
}

object ReminderNotifier {
    const val CHANNEL_ID = "monthly_photo_review"
    const val EXTRA_REVIEW_MONTH = "review_month"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Monthly photo review",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "One reminder each month to review last month's photos."
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun show(context: Context, targetMonth: String) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_REVIEW_MONTH
            putExtra(EXTRA_REVIEW_MONTH, targetMonth)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            4201,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val month = runCatching { YearMonth.parse(targetMonth) }.getOrNull()
        val text = if (month != null) {
            "Time to review your photos from ${month.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${month.year}."
        } else {
            "Time to review last month's photos."
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Photo Declutter")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    const val NOTIFICATION_ID = 4202
}

/** Keeps the reminder date right after a time-zone or clock change. */
class ReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        Thread {
            try {
                val settings = runBlocking(Dispatchers.IO) {
                    SettingsRepository(appContext).settings.first()
                }
                ReminderScheduler(appContext).apply(settings.reminderEnabled, settings.reminderDay)
            } finally {
                pendingResult.finish()
            }
        }.start()
    }
}

