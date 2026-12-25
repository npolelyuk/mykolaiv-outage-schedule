package com.example.lightmykolaiv

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.format.DateTimeFormatter

class NotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    // Работает и при выключенных уведомлениях: от этого обновления зависит виджет.
    // Включены ли уведомления, проверяет каждый способ их отправки.
    override suspend fun doWork(): Result {
        val repo = ScraperRepository(applicationContext)
        val (fetchedSchedule, fetchedEmergency) = coroutineScope {
            val scheduleDeferred = async { repo.fetchSchedule() }
            val emergencyDeferred = async { repo.fetchEmergencyOutages() }
            scheduleDeferred.await() to emergencyDeferred.await()
        }

        if (fetchedEmergency != null) {
            checkAndNotifyEmergencyOutages(applicationContext, fetchedEmergency)
        }

        PowerWidget.refreshAll(applicationContext)
        OutageAlertScheduler.sync(applicationContext)

        if (fetchedSchedule == null) return Result.retry()

        val prefs = applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val queueKey = "${prefs.getInt("selected_group", 1)}.${prefs.getInt("selected_subgroup", 1)}"
        checkAndNotifyTomorrow(applicationContext, fetchedSchedule, queueKey)

        return Result.success()
    }

    companion object {
        fun checkAndNotifyTomorrow(context: Context, schedule: FullSchedule, queueKey: String) {
            val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("notifications_enabled", true)) return
            if (!prefs.getBoolean("notify_tomorrow_schedule", true)) return

            val tomorrowDate = kyivNow().toLocalDate().plusDays(1)
            val tomorrowDateStr = tomorrowDate.toString()
            if (prefs.getString("last_notified_tomorrow_date", null) == tomorrowDateStr) return

            if (schedule.getGroup(tomorrowDate, queueKey) != null) {
                val formatter = DateTimeFormatter.ofPattern("dd.MM")
                val dateFormatted = tomorrowDate.format(formatter)
                showNotification(
                    context = context,
                    title = "Оприлюднено графік на завтра!",
                    message = "З'явився графік відключень на $dateFormatted (Черга $queueKey)",
                    notificationId = 2001,
                    openTomorrow = true
                )
                prefs.edit().putString("last_notified_tomorrow_date", tomorrowDateStr).apply()
            }
        }

        fun checkAndNotifyEmergencyOutages(context: Context, state: EmergencyOutageState) {
            if (!state.isLoaded) return
            val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("notifications_enabled", true)) return
            if (!prefs.getBoolean("notify_emergency_outages", true)) return

            val currentSignature = state.activeSignature()
            val hasStoredBaseline = prefs.contains("last_emergency_active_signature")
            val previousSignature = prefs.getString("last_emergency_active_signature", "") ?: ""

            if (!hasStoredBaseline) {
                prefs.edit().putString("last_emergency_active_signature", currentSignature).apply()
                if (state.hasActiveOutages) {
                    showNotification(
                        context = context,
                        title = "Увага! Аварійні відключення",
                        message = "Наразі задіяні черги: ${state.activeSummaryText()}",
                        notificationId = 3001
                    )
                }
                return
            }

            if (currentSignature != previousSignature) {
                if (state.hasActiveOutages) {
                    showNotification(
                        context = context,
                        title = "Увага! Аварійні відключення",
                        message = "Задіяні черги: ${state.activeSummaryText()}",
                        notificationId = 3001
                    )
                } else {
                    showNotification(
                        context = context,
                        title = "Аварійні відключення скасовано",
                        message = "Усі черги ГАВ та СГАВ наразі не застосовуються",
                        notificationId = 3001
                    )
                }
                prefs.edit().putString("last_emergency_active_signature", currentSignature).apply()
            }
        }

        fun showNotification(
            context: Context,
            title: String,
            message: String,
            notificationId: Int = System.currentTimeMillis().toInt(),
            openTomorrow: Boolean = false
        ) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) {
                return
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (openTomorrow) {
                    putExtra("select_day", "TOMORROW")
                }
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, "power_notifications")
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)

            try {
                NotificationManagerCompat.from(context).notify(
                    notificationId,
                    builder.build()
                )
            } catch (e: SecurityException) {
                e.printStackTrace()
            }
        }
    }
}
