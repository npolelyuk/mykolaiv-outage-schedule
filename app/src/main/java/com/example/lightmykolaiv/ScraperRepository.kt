package com.example.lightmykolaiv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

class ScraperRepository(context: Context) {
    // Контекст оставляем для совместимости
    companion object {
        // Хранилище последнего загруженного графика и аварийных отключений
        var lastLoadedSchedule: FullSchedule? = null
        var lastLoadedEmergencyOutages: EmergencyOutageState? = null
        val KYIV_ZONE: ZoneId = ZoneId.of("Europe/Kyiv")

        val queueMap = mapOf(
            "1.1" to 14, "1.2" to 15, "2.1" to 16, "2.2" to 17,
            "3.1" to 19, "3.2" to 20, "4.1" to 21, "4.2" to 22,
            "5.1" to 24, "5.2" to 25, "6.1" to 26, "6.2" to 27
        )

        fun parseDateFromApi(fromStr: String?): LocalDate? {
            if (fromStr.isNullOrBlank()) return null
            return try {
                Instant.parse(fromStr).atZone(KYIV_ZONE).toLocalDate()
            } catch (e: Exception) {
                try {
                    OffsetDateTime.parse(fromStr).atZoneSameInstant(KYIV_ZONE).toLocalDate()
                } catch (e2: Exception) {
                    try {
                        LocalDate.parse(fromStr.substring(0, 10))
                    } catch (e3: Exception) {
                        null
                    }
                }
            }
        }

        private fun statusPriority(type: String?): Int = when (type?.uppercase()?.trim()) {
            "SURE_OFF" -> 5
            "OFF", "FORCE_OFF" -> 4
            "PROBABLY_OFF", "POSSIBLE_OFF" -> 3
            "ON", "ENABLE", "NOT_PLAN", "OK" -> 2
            "POSSIBLE_OUTAGE" -> 1
            else -> 0
        }

        private fun mapTypeToStatus(type: String?): PowerStatus = when (type?.uppercase()?.trim()) {
            "OFF", "SURE_OFF", "FORCE_OFF" -> PowerStatus.OFF
            "PROBABLY_OFF", "POSSIBLE_OFF" -> PowerStatus.MAYBE
            "POSSIBLE_OUTAGE" -> PowerStatus.POSSIBLE_OUTAGE
            "ON", "ENABLE", "NOT_PLAN", "OK" -> PowerStatus.ON
            else -> PowerStatus.ON
        }

        fun buildGroupsFromSeries(seriesList: List<ScheduleSeries>): Map<String, GroupSchedule> {
            val groupsMap = mutableMapOf<String, GroupSchedule>()
            queueMap.forEach { (queueName, targetId) ->
                val resolvedBySlot = mutableMapOf<Int, String?>()
                seriesList.forEach { item ->
                    if (item.outage_queue_id == targetId) {
                        val slot = item.time_series_id
                        val existing = resolvedBySlot[slot]
                        if (!resolvedBySlot.containsKey(slot) || statusPriority(item.type) > statusPriority(existing)) {
                            resolvedBySlot[slot] = item.type
                        }
                    }
                }
                val hours = (0..47).map { i ->
                    val status = if (resolvedBySlot.containsKey(i + 1)) {
                        mapTypeToStatus(resolvedBySlot[i + 1])
                    } else {
                        PowerStatus.ON
                    }
                    HourData(i, status)
                }
                groupsMap[queueName] = GroupSchedule(queueName, hours)
            }
            return groupsMap
        }

        fun mapOutageQueues(items: List<OutageQueueApiItem>, isSpecial: Boolean): List<EmergencyQueueItem> {
            return items
                .filter { it.deleted == 0 }
                .map {
                    EmergencyQueueItem(
                        id = it.id,
                        name = it.name,
                        isActive = it.enabled == 1,
                        isSpecial = isSpecial
                    )
                }
        }
    }

    private val api = Retrofit.Builder()
        .baseUrl("https://off.energy.mk.ua/api/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(EnergyApiService::class.java)

    suspend fun fetchSchedule(): FullSchedule? = withContext(Dispatchers.IO) {
        try {
            val response = api.getActiveSchedule()
            if (response.isEmpty()) return@withContext null

            val todayDate = LocalDate.now(KYIV_ZONE)
            val tomorrowDate = todayDate.plusDays(1)

            // Группируем серии по дате
            val seriesByDate = mutableMapOf<LocalDate, MutableList<ScheduleSeries>>()

            response.forEachIndexed { index, item ->
                val date = parseDateFromApi(item.from) ?: todayDate.plusDays(index.toLong())
                val list = seriesByDate.getOrPut(date) { mutableListOf() }
                list.addAll(item.series)
            }

            // Создаем DaySchedule для каждой даты
            val daySchedules = seriesByDate.map { (date, series) ->
                DaySchedule(
                    date = date,
                    groups = buildGroupsFromSeries(series)
                )
            }.sortedBy { it.date }

            val todaySchedule = daySchedules.find { it.date == todayDate }
                ?: daySchedules.firstOrNull()

            val tomorrowSchedule = daySchedules.find { it.date == tomorrowDate }
                ?: if (todaySchedule != null) daySchedules.find { it.date > todaySchedule.date } else null

            val finalSchedule = FullSchedule(
                today = todaySchedule,
                tomorrow = tomorrowSchedule,
                days = daySchedules,
                lastUpdated = LocalDateTime.now()
            )

            lastLoadedSchedule = finalSchedule
            finalSchedule
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun fetchEmergencyOutages(): EmergencyOutageState? = withContext(Dispatchers.IO) {
        try {
            coroutineScope {
                val gavDeferred = async {
                    runCatching { api.getOutageQueuesByType(1) }.getOrNull()
                }
                val sgavDeferred = async {
                    runCatching { api.getOutageQueuesByType(2) }.getOrNull()
                }

                val gavRaw = gavDeferred.await()
                val sgavRaw = sgavDeferred.await()

                if (gavRaw == null && sgavRaw == null) {
                    return@coroutineScope null
                }

                val prev = lastLoadedEmergencyOutages
                val state = EmergencyOutageState(
                    gav = gavRaw?.let { mapOutageQueues(it, isSpecial = false) } ?: prev?.gav.orEmpty(),
                    sgav = sgavRaw?.let { mapOutageQueues(it, isSpecial = true) } ?: prev?.sgav.orEmpty()
                )
                lastLoadedEmergencyOutages = state
                state
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}