package com.example.lightmykolaiv

import android.content.Context
import com.google.gson.Gson
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Последний загруженный график: в памяти и на диске, вместе с датами дней.
 * Благодаря этому график доступен после перезапуска процесса и без интернета.
 */
object ScheduleStore {
    private const val PREFS_NAME = "schedule_cache"
    private const val KEY_SCHEDULE = "schedule"

    @Volatile
    private var cached: FullSchedule? = null

    fun load(context: Context): FullSchedule? {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: prefs(context).getString(KEY_SCHEDULE, null)
                ?.let { decode(it) }
                ?.also { cached = it }
        }
    }

    fun save(context: Context, schedule: FullSchedule) {
        synchronized(this) {
            cached = schedule
            prefs(context).edit().putString(KEY_SCHEDULE, encode(schedule)).apply()
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Дата -> очередь -> статусы 48 слотов по порядку
    private class StoredSchedule(
        val lastUpdated: String? = null,
        val days: Map<String, Map<String, List<String>>>? = null
    )

    internal fun encode(schedule: FullSchedule): String = Gson().toJson(
        StoredSchedule(
            lastUpdated = schedule.lastUpdated?.toString(),
            days = schedule.days.associate { day ->
                day.date.toString() to day.groups.mapValues { (_, group) -> group.hours.map { it.status.name } }
            }
        )
    )

    /** Возвращает null, если сохранённые данные повреждены: тогда график просто загрузится заново. */
    internal fun decode(json: String): FullSchedule? = try {
        val stored = Gson().fromJson(json, StoredSchedule::class.java)
        FullSchedule(
            days = stored.days!!.map { (date, groups) ->
                DaySchedule(
                    date = LocalDate.parse(date),
                    groups = groups.mapValues { (queue, statuses) ->
                        GroupSchedule(queue, statuses.mapIndexed { i, s -> HourData(i, PowerStatus.valueOf(s)) })
                    }
                )
            }.sortedBy { it.date },
            lastUpdated = stored.lastUpdated?.let { LocalDateTime.parse(it) }
        )
    } catch (e: Exception) {
        null
    }
}
