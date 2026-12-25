package com.example.lightmykolaiv

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Графики публикуются по киевскому времени, поэтому «сегодня» и «сейчас» считаем по нему. */
val KYIV_ZONE: ZoneId = try {
    ZoneId.of("Europe/Kyiv")
} catch (e: Exception) {
    ZoneId.of("Europe/Kiev") // Старое имя зоны на устройствах без свежей базы часовых поясов
}

fun kyivNow(): LocalDateTime = LocalDateTime.now(KYIV_ZONE)

enum class PowerStatus {
    ON, OFF, SURE_OFF, MAYBE, POSSIBLE_OUTAGE;

    val isOutage: Boolean get() = this == OFF || this == SURE_OFF
}

enum class SelectedDay {
    TODAY, TOMORROW
}

data class HourData(
    val hour: Int,
    val status: PowerStatus
)

data class GroupSchedule(
    val id: String,
    val hours: List<HourData>
)

data class DaySchedule(
    val date: LocalDate,
    val groups: Map<String, GroupSchedule> = emptyMap()
)

/** График по датам. День всегда ищется по дате, чтобы не выдать один день за другой. */
data class FullSchedule(
    val days: List<DaySchedule> = emptyList(),
    val lastUpdated: LocalDateTime? = null
) {
    fun getScheduleForDate(date: LocalDate): DaySchedule? = days.find { it.date == date }

    fun getGroup(date: LocalDate, queueKey: String): GroupSchedule? =
        getScheduleForDate(date)?.groups?.get(queueKey)?.takeIf { it.hours.isNotEmpty() }

    fun hasScheduleFor(date: LocalDate): Boolean = getScheduleForDate(date)?.groups?.isNotEmpty() == true
}

data class NotificationSettings(
    val enabled: Boolean = false,
    val outageLeadTime: Int = 15,
    val restoreLeadTime: Int = 5,
    val notifyTomorrow: Boolean = true
)

data class TimeUntilChange(
    val hours: Long,
    val minutes: Long,
    val seconds: Long,
    val nextStatus: PowerStatus
)

data class EmergencyQueueItem(
    val id: Int,
    val name: String,
    val isActive: Boolean,
    val isSpecial: Boolean = false
) {
    val displayName: String
        get() = if (isSpecial) "СГАВ $name" else "ГАВ $name"
}

data class EmergencyOutageState(
    val gav: List<EmergencyQueueItem> = emptyList(),
    val sgav: List<EmergencyQueueItem> = emptyList(),
    /** Очереди графика (например, "1.1"), которые отключены прямо сейчас: «Поточне відключення» на сайте. */
    val currentOutageQueues: Set<String> = emptySet()
) {
    val activeGav: List<EmergencyQueueItem> get() = gav.filter { it.isActive }
    val activeSgav: List<EmergencyQueueItem> get() = sgav.filter { it.isActive }
    val totalActiveCount: Int get() = activeGav.size + activeSgav.size
    val hasActiveOutages: Boolean get() = totalActiveCount > 0
    val isLoaded: Boolean get() = gav.isNotEmpty() || sgav.isNotEmpty()

    fun activeSummaryText(): String =
        (activeGav + activeSgav).joinToString(", ") { it.displayName }

    fun activeSignature(): String =
        (activeGav.map { "gav:${it.id}" } + activeSgav.map { "sgav:${it.id}" })
            .sorted()
            .joinToString(",")
}


