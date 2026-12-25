package com.example.lightmykolaiv

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.concurrent.thread

data class AlertSettings(
    val minutesBeforeOff: Int,
    val minutesBeforeOn: Int,
    val notifyOnYellow: Boolean
)

/** Уведомление о переходе в [status], который произойдёт в [target]. Показать его нужно в [trigger]. */
data class OutageAlert(
    val queueKey: String,
    val target: LocalDateTime,
    val trigger: LocalDateTime,
    val status: PowerStatus
) {
    val isOutage: Boolean get() = status == PowerStatus.OFF
    val key: String get() = "$queueKey|$status|$target"
}

/** Чистый расчёт времени уведомлений, без Android API. */
object OutageAlertPlanner {
    // Если система разбудила нас с опозданием, ещё столько времени сообщаем о наступившем событии
    private const val LATE_GRACE_MINUTES = 5L

    fun upcomingAlerts(
        schedule: FullSchedule,
        queueKey: String,
        now: LocalDateTime,
        settings: AlertSettings
    ): List<OutageAlert> {
        val earliestTarget = now.minusMinutes(LATE_GRACE_MINUTES)
        val alerts = mutableListOf<OutageAlert>()
        var previous: PowerStatus? = null
        var awaitingRestore = false
        var expectedDate: LocalDate? = null

        for (day in schedule.days.sortedBy { it.date }) {
            // Между днями пропуск: что было перед полуночью, неизвестно
            if (day.date != expectedDate) {
                previous = null
                awaitingRestore = false
            }
            expectedDate = day.date.plusDays(1)

            val hours = day.groups[queueKey]?.hours.orEmpty()
            if (hours.isEmpty()) expectedDate = null

            for (slot in hours) {
                val status = slot.status
                val isAlert = when (status) {
                    PowerStatus.OFF -> previous != null && previous != PowerStatus.OFF
                    PowerStatus.ON -> awaitingRestore
                    PowerStatus.MAYBE, PowerStatus.POSSIBLE_OUTAGE -> awaitingRestore && settings.notifyOnYellow
                }
                if (status == PowerStatus.OFF) {
                    awaitingRestore = true
                } else if (isAlert || status == PowerStatus.ON) {
                    awaitingRestore = false
                }
                previous = status

                val target = day.date.atStartOfDay().plusMinutes(slot.hour * 30L)
                if (isAlert && !target.isBefore(earliestTarget)) {
                    val lead = if (status == PowerStatus.OFF) settings.minutesBeforeOff else settings.minutesBeforeOn
                    alerts += OutageAlert(queueKey, target, target.minusMinutes(lead.toLong()), status)
                }
            }
        }
        return alerts
    }

    /** Полных или начатых минут до события; 0, если оно уже наступило. */
    fun minutesLeft(now: LocalDateTime, target: LocalDateTime): Long {
        val seconds = Duration.between(now, target).seconds
        return if (seconds <= 0) 0 else (seconds + 59) / 60
    }
}

/** Показывает наступившие уведомления и ставит будильник на следующее. */
object OutageAlertScheduler {
    private const val KEY_NOTIFIED = "notified_alerts"

    @Synchronized
    fun sync(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val schedule = ScheduleStore.load(app)

        if (!prefs.getBoolean("notifications_enabled", true) || schedule == null) {
            cancelAlarm(app)
            return
        }

        val queueKey = "${prefs.getInt("selected_group", 1)}.${prefs.getInt("selected_subgroup", 1)}"
        val settings = AlertSettings(
            minutesBeforeOff = prefs.getInt("mins_off", 15),
            minutesBeforeOn = prefs.getInt("mins_on", 5),
            notifyOnYellow = prefs.getBoolean("notify_on_yellow", false)
        )
        val now = kyivNow()
        val alerts = OutageAlertPlanner.upcomingAlerts(schedule, queueKey, now, settings)
        val notified = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()

        val due = alerts.filter { !it.trigger.isAfter(now) }
        due.filter { it.key !in notified }.forEach { show(app, it, now) }
        // Прошедшие события больше не нужны, поэтому храним только ещё актуальные
        prefs.edit().putStringSet(KEY_NOTIFIED, due.map { it.key }.toSet() + notified.filter { key -> alerts.any { it.key == key } }).apply()

        val next = alerts.filter { it.trigger.isAfter(now) }.minByOrNull { it.trigger }
        if (next == null) cancelAlarm(app) else setAlarm(app, next.trigger)
    }

    private fun show(context: Context, alert: OutageAlert, now: LocalDateTime) {
        val minutes = OutageAlertPlanner.minutesLeft(now, alert.target)
        if (alert.isOutage) {
            NotificationWorker.showNotification(
                context,
                title = "Увага! Відключення",
                message = if (minutes > 0) "Через $minutes хв світло вимкнуть (Черга ${alert.queueKey})" else "Світло вимикають зараз!",
                notificationId = 1001
            )
        } else {
            val statusText = when (alert.status) {
                PowerStatus.MAYBE -> "жовту зону (Можливо)"
                PowerStatus.POSSIBLE_OUTAGE -> "зону можливого відключення"
                else -> "зелену зону"
            }
            NotificationWorker.showNotification(
                context,
                title = "Скоро буде світло!",
                message = if (minutes > 0) "Через $minutes хв перехід у $statusText" else "Вмикають світло! ($statusText)",
                notificationId = 1002
            )
        }
    }

    private fun setAlarm(context: Context, trigger: LocalDateTime) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val triggerMs = trigger.atZone(KYIV_ZONE).toInstant().toEpochMilli()
        val intent = alarmIntent(context)
        val canBeExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        try {
            if (canBeExact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, intent)
                return
            }
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
        // Без разрешения на точные будильники система может задержать уведомление
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, intent)
    }

    private fun cancelAlarm(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context))
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, OutageAlertReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/** Срабатывает по будильнику, а также после перезагрузки, обновления приложения и перевода часов. */
class OutageAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            try {
                OutageAlertScheduler.sync(context)
            } finally {
                pending.finish()
            }
        }
    }
}
